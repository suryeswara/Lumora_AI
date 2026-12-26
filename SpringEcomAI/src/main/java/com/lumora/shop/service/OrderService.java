package com.lumora.shop.service;

import com.lumora.shop.exception.BadRequestException;
import com.lumora.shop.exception.InsufficientStockException;
import com.lumora.shop.exception.InvalidOrderStateException;
import com.lumora.shop.exception.ResourceNotFoundException;
import com.lumora.shop.model.AppUser;
import com.lumora.shop.model.Order;
import com.lumora.shop.model.OrderItem;
import com.lumora.shop.model.OrderStatus;
import com.lumora.shop.model.PaymentStatus;
import com.lumora.shop.model.Product;
import com.lumora.shop.model.dto.OrderItemRequest;
import com.lumora.shop.model.dto.OrderItemResponse;
import com.lumora.shop.model.dto.OrderRequest;
import com.lumora.shop.model.dto.OrderResponse;
import com.lumora.shop.model.dto.ShippingAddress;
import com.lumora.shop.repo.OrderRepo;
import com.lumora.shop.repo.ProductRepo;
import com.lumora.shop.repo.UserRepo;
import com.lumora.shop.shipping.DeliveryEstimator;
import com.lumora.shop.vector.VectorDocs;
import com.lumora.shop.vector.VectorUpsertEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepo orderRepo;
    private final ProductRepo productRepo;
    private final UserRepo userRepo;
    private final ApplicationEventPublisher events;
    private final PaymentService paymentService;
    private final long paymentWindowMinutes;
    private final String originPincode;

    public OrderService(OrderRepo orderRepo, ProductRepo productRepo, UserRepo userRepo,
                        ApplicationEventPublisher events, PaymentService paymentService,
                        @Value("${app.payment.window-minutes:15}") long paymentWindowMinutes,
                        @Value("${app.shipping.origin-pincode:500001}") String originPincode) {
        if (!DeliveryEstimator.isValidPincode(originPincode)) {
            throw new IllegalStateException("app.shipping.origin-pincode must be a 6 digit pincode");
        }
        this.orderRepo = orderRepo;
        this.productRepo = productRepo;
        this.userRepo = userRepo;
        this.events = events;
        this.paymentService = paymentService;
        this.paymentWindowMinutes = paymentWindowMinutes;
        this.originPincode = originPincode;
    }

    /**
     * Places an order atomically: either every line is reserved and the order is saved, or nothing changes.
     * Concurrency: each product row is locked (SELECT ... FOR UPDATE) before its stock is checked, and rows are
     * always locked in ascending product-id order so two orders can never deadlock each other.
     * The order starts as PLACED with payment PENDING: the customer has a limited time to pay, after which the
     * order is cancelled and the stock returns (see PaymentExpiryJob).
     * Vector-store updates are published as events and applied only after COMMIT.
     */
    @Transactional
    public OrderResponse placeOrder(OrderRequest request, String userEmail) {
        AppUser user = userRepo.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));

        // Merge duplicate lines; TreeMap iterates in ascending product-id order (deterministic lock order).
        Map<Integer, Integer> wanted = new TreeMap<>();
        for (OrderItemRequest line : request.items()) {
            wanted.merge(line.productId(), line.quantity(), Integer::sum);
        }

        Instant now = Instant.now();
        Order order = new Order();
        order.setUser(user);   // owner comes from the verified JWT, never from the request body
        order.setOrderId("ORD" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase());
        order.setCustomerName(request.customerName());
        order.setEmail(request.email());
        order.setOrderDate(LocalDate.now());
        order.setStatus(OrderStatus.PLACED);

        // A copy of the delivery details: editing the profile later never changes an existing order
        order.setShippingPhone(request.phone());
        order.setShippingLine1(request.addressLine1().trim());
        order.setShippingLine2(request.addressLine2() == null || request.addressLine2().isBlank()
                ? null : request.addressLine2().trim());
        order.setShippingCity(request.city().trim());
        order.setShippingState(request.state().trim());
        order.setShippingPincode(request.pincode());

        order.setPaymentStatus(PaymentStatus.PENDING);
        order.setCreatedAt(now);
        order.setPaymentDeadline(now.plus(paymentWindowMinutes, ChronoUnit.MINUTES));

        List<OrderItem> orderItems = new ArrayList<>();
        List<Product> changedProducts = new ArrayList<>();

        for (Map.Entry<Integer, Integer> line : wanted.entrySet()) {
            int productId = line.getKey();
            int quantity = line.getValue();

            Product product = productRepo.findByIdForUpdate(productId)
                    .orElseThrow(() -> new ResourceNotFoundException("Product " + productId + " not found"));

            if (product.getStockQuantity() < quantity) {
                throw new InsufficientStockException("Insufficient stock for " + product.getName()
                        + " (available: " + product.getStockQuantity() + ", requested: " + quantity + ")");
            }

            product.setStockQuantity(product.getStockQuantity() - quantity);   // flushed at commit
            changedProducts.add(product);

            orderItems.add(OrderItem.builder()
                    .product(product)
                    .quantity(quantity)
                    .totalPrice(product.getPrice().multiply(BigDecimal.valueOf(quantity)))
                    .order(order)
                    .build());
        }

        order.setItems(orderItems);
        Order saved = orderRepo.save(order);

        changedProducts.forEach(this::publishProduct);
        publishOrder(saved);
        return toResponse(saved);
    }

    /** Customer cancels their own order (admins may cancel any). Allowed only before shipping; stock is restored. */
    @Transactional
    public OrderResponse cancelOrder(String orderId, String callerEmail, boolean admin) {
        // Lock the row first, then check ownership. A customer asking for someone else's order gets
        // "not found", not "forbidden", so order ids cannot be probed.
        Order order = orderRepo.findByOrderIdForUpdate(orderId)
                .filter(o -> admin || ownedBy(o, callerEmail))
                .orElseThrow(() -> new ResourceNotFoundException("Order " + orderId + " not found"));

        if (!order.getStatus().isCancellable()) {
            throw new InvalidOrderStateException(
                    "Order " + orderId + " can no longer be cancelled (status: " + order.getStatus() + ")");
        }
        return applyStatus(order, OrderStatus.CANCELLED);
    }

    /** ADMIN: move an order forward along its lifecycle. Illegal jumps are rejected. */
    @Transactional
    public OrderResponse updateStatus(String orderId, OrderStatus next) {
        Order order = orderRepo.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order " + orderId + " not found"));

        if (!order.getStatus().canTransitionTo(next)) {
            throw new InvalidOrderStateException(
                    "Cannot change order " + orderId + " from " + order.getStatus() + " to " + next);
        }
        // Orders are only confirmed once the money has arrived (legacy orders have no payment state)
        if (next == OrderStatus.CONFIRMED && order.getPaymentStatus() == PaymentStatus.PENDING) {
            throw new InvalidOrderStateException("Order " + orderId + " cannot be confirmed until it is paid");
        }
        return applyStatus(order, next);
    }

    /** ADMIN: send the customer the expected delivery date. */
    @Transactional
    public OrderResponse setExpectedDeliveryDate(String orderId, LocalDate date) {
        Order order = orderRepo.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order " + orderId + " not found"));

        if (order.getStatus() == OrderStatus.CANCELLED || order.getStatus() == OrderStatus.DELIVERED) {
            throw new InvalidOrderStateException("A delivery date cannot be set for an order that is "
                    + order.getStatus().name().toLowerCase());
        }
        if (date.isBefore(LocalDate.now())) {
            throw new BadRequestException("The delivery date cannot be in the past");
        }
        order.setExpectedDeliveryDate(date);
        publishOrder(order);
        return toResponse(order);
    }

    /** Ids of orders whose payment window has closed. Read by PaymentExpiryJob. */
    @Transactional(readOnly = true)
    public List<String> findExpiredOrderIds(Instant now) {
        return orderRepo.findByStatusAndPaymentStatusAndPaymentDeadlineBefore(
                        OrderStatus.PLACED, PaymentStatus.PENDING, now)
                .stream().map(Order::getOrderId).toList();
    }

    /**
     * Cancels one unpaid order whose window has closed. The row lock plus the re-check make this safe even if the
     * customer pays at the same moment, or if several application instances run the job.
     */
    @Transactional
    public boolean expireOne(String orderId, Instant now) {
        Order order = orderRepo.findByOrderIdForUpdate(orderId).orElse(null);
        if (order == null
                || order.getStatus() != OrderStatus.PLACED
                || order.getPaymentStatus() != PaymentStatus.PENDING
                || order.getPaymentDeadline() == null
                || !order.getPaymentDeadline().isBefore(now)) {
            return false;
        }
        applyStatus(order, OrderStatus.CANCELLED);
        return true;
    }

    private static boolean ownedBy(Order order, String email) {
        return order.getUser() != null && email != null && email.equals(order.getUser().getEmail());
    }

    private OrderResponse applyStatus(Order order, OrderStatus next) {
        if (next == OrderStatus.CANCELLED) {
            restoreStock(order);
            paymentService.settleOnCancel(order);   // refund if paid, void if unpaid
        }
        order.setStatus(next);
        publishOrder(order);
        return toResponse(order);
    }

    private void restoreStock(Order order) {
        List<OrderItem> items = new ArrayList<>(order.getItems());
        items.sort(Comparator.comparingInt(i -> i.getProduct().getId()));      // same lock order as placeOrder
        for (OrderItem item : items) {
            productRepo.findByIdForUpdate(item.getProduct().getId()).ifPresent(product -> {
                product.setStockQuantity(product.getStockQuantity() + item.getQuantity());
                publishProduct(product);
            });
        }
    }

    /** ADMIN view: every order. */
    @Transactional(readOnly = true)
    public List<OrderResponse> getAllOrderResponses() {
        return orderRepo.findAll().stream().map(this::toResponse).toList();
    }

    /** USER view: only the caller's own orders. */
    @Transactional(readOnly = true)
    public List<OrderResponse> getOrderResponsesForUser(String email) {
        return orderRepo.findByUser_Email(email).stream().map(this::toResponse).toList();
    }

    private void publishProduct(Product product) {
        events.publishEvent(new VectorUpsertEvent(
                VectorDocs.productFilter(product.getId()),
                VectorDocs.productContent(product),
                VectorDocs.productMetadata(product.getId())));
    }

    private void publishOrder(Order order) {
        events.publishEvent(new VectorUpsertEvent(
                VectorDocs.orderFilter(order.getOrderId()),
                VectorDocs.orderContent(order),
                VectorDocs.orderMetadata(order)));
    }

    private OrderResponse toResponse(Order order) {
        List<OrderItemResponse> itemResponses = order.getItems().stream()
                .map(i -> new OrderItemResponse(i.getProduct().getName(), i.getQuantity(), i.getTotalPrice()))
                .toList();
        BigDecimal total = order.getItems().stream()
                .map(OrderItem::getTotalPrice).reduce(BigDecimal.ZERO, BigDecimal::add);

        ShippingAddress shipping = order.getShippingPincode() == null ? null : new ShippingAddress(
                order.getShippingPhone(), order.getShippingLine1(), order.getShippingLine2(),
                order.getShippingCity(), order.getShippingState(), order.getShippingPincode());

        // A pincode based estimate to help the admin choose a date; only for orders still on their way
        boolean open = order.getStatus() != null
                && order.getStatus() != OrderStatus.CANCELLED && order.getStatus() != OrderStatus.DELIVERED;
        LocalDate suggested = open && DeliveryEstimator.isValidPincode(order.getShippingPincode())
                ? DeliveryEstimator.estimate(originPincode, order.getShippingPincode(), LocalDate.now())
                : null;

        return new OrderResponse(
                order.getOrderId(),
                order.getCustomerName(),
                order.getEmail(),
                order.getStatus() == null ? null : order.getStatus().name(),
                order.getOrderDate(),
                itemResponses,
                total,
                shipping,
                order.getPaymentStatus() == null ? null : order.getPaymentStatus().name(),
                order.getPaymentMethod() == null ? null : order.getPaymentMethod().name(),
                order.getPaymentReference(),
                order.getPaymentDeadline(),
                order.getExpectedDeliveryDate(),
                suggested);
    }
}

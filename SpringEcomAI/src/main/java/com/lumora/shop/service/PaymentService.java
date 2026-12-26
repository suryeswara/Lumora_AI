package com.lumora.shop.service;

import com.lumora.shop.exception.BadRequestException;
import com.lumora.shop.exception.InvalidOrderStateException;
import com.lumora.shop.exception.ResourceNotFoundException;
import com.lumora.shop.model.Order;
import com.lumora.shop.model.OrderItem;
import com.lumora.shop.model.OrderStatus;
import com.lumora.shop.model.Payment;
import com.lumora.shop.model.PaymentMethod;
import com.lumora.shop.model.PaymentStatus;
import com.lumora.shop.model.TransactionStatus;
import com.lumora.shop.model.dto.PayRequest;
import com.lumora.shop.model.dto.PaymentResponse;
import com.lumora.shop.payment.ChargeRequest;
import com.lumora.shop.payment.ChargeResult;
import com.lumora.shop.payment.PaymentGateway;
import com.lumora.shop.payment.RefundResult;
import com.lumora.shop.repo.OrderRepo;
import com.lumora.shop.repo.PaymentRepo;
import com.lumora.shop.vector.VectorDocs;
import com.lumora.shop.vector.VectorUpsertEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Takes payments through a {@link PaymentGateway} and keeps the order's payment state in step.
 */
@Service
public class PaymentService {

    static final String CURRENCY = "INR";

    private final PaymentGateway gateway;
    private final OrderRepo orderRepo;
    private final PaymentRepo paymentRepo;
    private final ApplicationEventPublisher events;

    public PaymentService(PaymentGateway gateway, OrderRepo orderRepo, PaymentRepo paymentRepo,
                          ApplicationEventPublisher events) {
        this.gateway = gateway;
        this.orderRepo = orderRepo;
        this.paymentRepo = paymentRepo;
        this.events = events;
    }

    @Transactional
    public PaymentResponse pay(String orderId, String callerEmail, PayRequest request, String idempotencyKey) {
        requireDetails(request);
        String key = (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim();

        if (key != null) {
            Optional<Payment> previous = paymentRepo.findByIdempotencyKey(key);
            if (previous.isPresent()) return replay(previous.get(), orderId, callerEmail);
        }

        Order order = orderRepo.findByOrderIdForUpdate(orderId)
                .filter(o -> ownedBy(o, callerEmail))
                .orElseThrow(() -> new ResourceNotFoundException("Order " + orderId + " not found"));

        if (key != null) {
            Optional<Payment> previous = paymentRepo.findByIdempotencyKey(key);
            if (previous.isPresent()) return replay(previous.get(), orderId, callerEmail);
        }

        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            throw new InvalidOrderStateException("Order " + orderId + " is already paid");
        }
        if (order.getStatus() != OrderStatus.PLACED || order.getPaymentStatus() != PaymentStatus.PENDING) {
            throw new InvalidOrderStateException("Order " + orderId + " is no longer awaiting payment");
        }
        Instant now = Instant.now();
        if (order.getPaymentDeadline() != null && now.isAfter(order.getPaymentDeadline())) {
            throw new InvalidOrderStateException("The payment window for order " + orderId + " has closed");
        }

        BigDecimal amount = totalOf(order);
        ChargeResult result = gateway.charge(new ChargeRequest(order.getOrderId(), amount, request.method(),
                request.cardNumber(), request.cardExpiry(), request.cardCvv(), request.upiId()));

        Payment payment = Payment.builder()
                .paymentId("PAY" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase())
                .order(order)
                .amount(amount)
                .currency(CURRENCY)
                .method(request.method())
                .status(result.success() ? TransactionStatus.SUCCEEDED : TransactionStatus.FAILED)
                .gatewayTransactionId(result.transactionId())
                .failureCode(result.failureCode())
                .failureMessage(result.success() ? null : result.message())
                .cardBrand(result.cardBrand())
                .last4(result.last4())
                .upiId(request.method() == PaymentMethod.UPI ? maskUpi(request.upiId()) : null)
                .idempotencyKey(key)
                .createdAt(now)
                .build();
        paymentRepo.save(payment);

        if (result.success()) {
            order.setPaymentStatus(PaymentStatus.PAID);
            order.setPaymentMethod(request.method());
            order.setPaymentReference(result.transactionId());
            order.setPaidAt(now);
            events.publishEvent(new VectorUpsertEvent(
                    VectorDocs.orderFilter(order.getOrderId()),
                    VectorDocs.orderContent(order),
                    VectorDocs.orderMetadata(order)));
        }
        return toResponse(payment, order);
    }

    public void settleOnCancel(Order order) {
        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            Payment payment = paymentRepo
                    .findFirstByOrderAndStatusOrderByCreatedAtDesc(order, TransactionStatus.SUCCEEDED)
                    .orElse(null);
            if (payment != null) {
                RefundResult refund = gateway.refund(payment.getGatewayTransactionId(), payment.getAmount());
                if (!refund.success()) {
                    throw new IllegalStateException("The refund failed, so the order was not cancelled: " + refund.message());
                }
                payment.setStatus(TransactionStatus.REFUNDED);
                payment.setRefundId(refund.refundId());
                payment.setRefundedAt(Instant.now());
            }
            order.setPaymentStatus(PaymentStatus.REFUNDED);
        } else if (order.getPaymentStatus() == PaymentStatus.PENDING) {
            order.setPaymentStatus(PaymentStatus.VOIDED);
        }
    }

    private PaymentResponse replay(Payment previous, String orderId, String callerEmail) {
        Order order = previous.getOrder();
        if (!order.getOrderId().equals(orderId) || !ownedBy(order, callerEmail)) {
            throw new InvalidOrderStateException("That idempotency key was already used for a different order");
        }
        return toResponse(previous, order);
    }

    private static void requireDetails(PayRequest request) {
        if (request.method() == PaymentMethod.CARD) {
            if (isBlank(request.cardNumber()) || isBlank(request.cardExpiry()) || isBlank(request.cardCvv())) {
                throw new BadRequestException("Enter the card number, expiry date and CVV");
            }
        } else if (request.method() == PaymentMethod.UPI) {
            if (isBlank(request.upiId())) {
                throw new BadRequestException("Enter your UPI ID");
            }
        } else {
            throw new BadRequestException("Choose CARD or UPI to pay online");
        }
    }

    private static boolean ownedBy(Order order, String email) {
        return order.getUser() != null && email != null && email.equals(order.getUser().getEmail());
    }

    private static BigDecimal totalOf(Order order) {
        return order.getItems().stream().map(OrderItem::getTotalPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static String maskUpi(String upiId) {
        if (upiId == null) return null;
        int at = upiId.indexOf('@');
        if (at < 1) return "***";
        return upiId.charAt(0) + "***" + upiId.substring(at);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static PaymentResponse toResponse(Payment payment, Order order) {
        return new PaymentResponse(
                payment.getPaymentId(),
                order.getOrderId(),
                payment.getStatus() == TransactionStatus.FAILED ? "FAILED" : "SUCCEEDED",
                payment.getMethod().name(),
                payment.getAmount(),
                payment.getCurrency(),
                payment.getStatus() == TransactionStatus.FAILED ? payment.getFailureMessage() : "Payment successful",
                payment.getFailureCode(),
                order.getPaymentStatus() == null ? null : order.getPaymentStatus().name(),
                payment.getCardBrand(),
                payment.getLast4());
    }
}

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
import com.lumora.shop.model.Role;
import com.lumora.shop.model.dto.OrderItemRequest;
import com.lumora.shop.model.dto.OrderRequest;
import com.lumora.shop.model.dto.OrderResponse;
import com.lumora.shop.repo.OrderRepo;
import com.lumora.shop.repo.ProductRepo;
import com.lumora.shop.repo.UserRepo;
import com.lumora.shop.shipping.DeliveryEstimator;
import com.lumora.shop.vector.VectorUpsertEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Pure unit tests (repositories mocked). Locking, rollback and expiry against a real DB are in OrderServiceIntegrationTest. */
class OrderServiceTest {

    private final OrderRepo orderRepo = mock(OrderRepo.class);
    private final ProductRepo productRepo = mock(ProductRepo.class);
    private final UserRepo userRepo = mock(UserRepo.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final PaymentService paymentService = mock(PaymentService.class);
    private final OrderService service = new OrderService(orderRepo, productRepo, userRepo, events, paymentService, 15, "500001");

    private final AppUser user = AppUser.builder().id(1L).email("u@shop.test").fullName("U")
            .passwordHash("x").role(Role.USER).build();

    @BeforeEach
    void setUp() {
        when(userRepo.findByEmail("u@shop.test")).thenReturn(Optional.of(user));
        when(orderRepo.save(any(Order.class))).thenAnswer(i -> i.getArgument(0));
    }

    private static Product product(int id, String name, int stock, String price) {
        Product p = new Product();
        p.setId(id);
        p.setName(name);
        p.setPrice(new BigDecimal(price));
        p.setStockQuantity(stock);
        return p;
    }

    private static OrderRequest request(OrderItemRequest... lines) {
        return new OrderRequest("Asha", "asha@x.com", "9876543210", "12 Lake Road", "Near the park",
                "Hyderabad", "Telangana", "500081", List.of(lines));
    }

    private static Order existingOrder(String orderId, OrderStatus status, PaymentStatus payment, AppUser owner, OrderItem... items) {
        Order o = new Order();
        o.setOrderId(orderId);
        o.setStatus(status);
        o.setPaymentStatus(payment);
        o.setUser(owner);
        o.setItems(new ArrayList<>(List.of(items)));
        return o;
    }

    private static OrderItem line(Product p, int qty) {
        return OrderItem.builder().product(p).quantity(qty)
                .totalPrice(p.getPrice().multiply(BigDecimal.valueOf(qty))).build();
    }

    // ---------------- placeOrder ----------------

    @Test
    void placeOrder_reservesStock_linksOwner_andPublishesIndexEvents() {
        Product p = product(5, "Laptop", 10, "100.00");
        when(productRepo.findByIdForUpdate(5)).thenReturn(Optional.of(p));

        OrderResponse res = service.placeOrder(request(new OrderItemRequest(5, 3)), "u@shop.test");

        assertThat(p.getStockQuantity()).isEqualTo(7);
        assertThat(res.status()).isEqualTo("PLACED");
        assertThat(res.items()).hasSize(1);
        assertThat(res.items().get(0).totalPrice()).isEqualByComparingTo("300.00");
        assertThat(res.total()).isEqualByComparingTo("300.00");

        ArgumentCaptor<Order> saved = ArgumentCaptor.forClass(Order.class);
        verify(orderRepo).save(saved.capture());
        assertThat(saved.getValue().getUser()).isSameAs(user);

        // one embedding refresh for the product, one for the order
        verify(events, times(2)).publishEvent(any(VectorUpsertEvent.class));
    }

    @Test
    void placeOrder_copiesTheDeliveryDetails_andStartsUnpaidWithAPaymentDeadline() {
        when(productRepo.findByIdForUpdate(5)).thenReturn(Optional.of(product(5, "Laptop", 10, "100.00")));

        OrderResponse res = service.placeOrder(request(new OrderItemRequest(5, 1)), "u@shop.test");

        ArgumentCaptor<Order> saved = ArgumentCaptor.forClass(Order.class);
        verify(orderRepo).save(saved.capture());
        Order order = saved.getValue();
        assertThat(order.getShippingPhone()).isEqualTo("9876543210");
        assertThat(order.getShippingLine1()).isEqualTo("12 Lake Road");
        assertThat(order.getShippingCity()).isEqualTo("Hyderabad");
        assertThat(order.getShippingPincode()).isEqualTo("500081");
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(Duration.between(order.getCreatedAt(), order.getPaymentDeadline())).isEqualTo(Duration.ofMinutes(15));

        assertThat(res.paymentStatus()).isEqualTo("PENDING");
        assertThat(res.shipping().pincode()).isEqualTo("500081");
        assertThat(res.paymentDeadline()).isEqualTo(order.getPaymentDeadline());
    }

    @Test
    void placeOrder_insufficientStock_savesNothingAndPublishesNothing() {
        Product p = product(5, "Laptop", 2, "100.00");
        when(productRepo.findByIdForUpdate(5)).thenReturn(Optional.of(p));

        assertThatThrownBy(() -> service.placeOrder(request(new OrderItemRequest(5, 3)), "u@shop.test"))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("Laptop");

        verify(orderRepo, never()).save(any());
        verifyNoInteractions(events);
    }

    @Test
    void placeOrder_mergesDuplicateLines() {
        Product p = product(5, "Laptop", 10, "100.00");
        when(productRepo.findByIdForUpdate(5)).thenReturn(Optional.of(p));

        OrderResponse res = service.placeOrder(
                request(new OrderItemRequest(5, 2), new OrderItemRequest(5, 3)), "u@shop.test");

        assertThat(p.getStockQuantity()).isEqualTo(5);
        assertThat(res.items()).hasSize(1);
        assertThat(res.items().get(0).quantity()).isEqualTo(5);
    }

    @Test
    void placeOrder_locksProductsInAscendingIdOrder_toAvoidDeadlocks() {
        when(productRepo.findByIdForUpdate(3)).thenReturn(Optional.of(product(3, "A", 5, "10")));
        when(productRepo.findByIdForUpdate(9)).thenReturn(Optional.of(product(9, "B", 5, "10")));

        service.placeOrder(request(new OrderItemRequest(9, 1), new OrderItemRequest(3, 1)), "u@shop.test");

        InOrder order = inOrder(productRepo);
        order.verify(productRepo).findByIdForUpdate(3);
        order.verify(productRepo).findByIdForUpdate(9);
    }

    @Test
    void placeOrder_unknownProduct_isNotFound() {
        when(productRepo.findByIdForUpdate(77)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.placeOrder(request(new OrderItemRequest(77, 1)), "u@shop.test"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void constructor_rejectsAnInvalidOriginPincode() {
        assertThatThrownBy(() -> new OrderService(orderRepo, productRepo, userRepo, events, paymentService, 15, "12"))
                .isInstanceOf(IllegalStateException.class);
    }

    // ---------------- cancel ----------------

    @Test
    void cancel_restoresStock_settlesThePayment_andMarksCancelled() {
        Product p = product(5, "Laptop", 7, "100.00");
        Order o = existingOrder("ORD1", OrderStatus.PLACED, PaymentStatus.PAID, user, line(p, 3));
        when(orderRepo.findByOrderIdForUpdate("ORD1")).thenReturn(Optional.of(o));
        when(productRepo.findByIdForUpdate(5)).thenReturn(Optional.of(p));

        OrderResponse res = service.cancelOrder("ORD1", "u@shop.test", false);

        assertThat(res.status()).isEqualTo("CANCELLED");
        assertThat(p.getStockQuantity()).isEqualTo(10);
        verify(paymentService).settleOnCancel(o);                       // refund if paid, void if unpaid
        verify(events, times(2)).publishEvent(any(VectorUpsertEvent.class));   // product + order
    }

    @Test
    void cancel_afterShipping_isRejected_andStockUntouched() {
        Product p = product(5, "Laptop", 7, "100.00");
        Order o = existingOrder("ORD1", OrderStatus.SHIPPED, PaymentStatus.PAID, user, line(p, 3));
        when(orderRepo.findByOrderIdForUpdate("ORD1")).thenReturn(Optional.of(o));

        assertThatThrownBy(() -> service.cancelOrder("ORD1", "u@shop.test", false))
                .isInstanceOf(InvalidOrderStateException.class);
        assertThat(p.getStockQuantity()).isEqualTo(7);
        verify(paymentService, never()).settleOnCancel(any());
    }

    @Test
    void cancel_someoneElsesOrder_looksLikeNotFound() {
        AppUser other = AppUser.builder().id(2L).email("other@shop.test").fullName("O").passwordHash("x").role(Role.USER).build();
        Order theirs = existingOrder("ORD1", OrderStatus.PLACED, PaymentStatus.PAID, other);
        when(orderRepo.findByOrderIdForUpdate("ORD1")).thenReturn(Optional.of(theirs));

        assertThatThrownBy(() -> service.cancelOrder("ORD1", "u@shop.test", false))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(theirs.getStatus()).isEqualTo(OrderStatus.PLACED);
        verify(paymentService, never()).settleOnCancel(any());
    }

    @Test
    void cancel_asAdmin_canTargetAnyOrder() {
        Product p = product(5, "Laptop", 7, "100.00");
        Order o = existingOrder("ORD1", OrderStatus.CONFIRMED, PaymentStatus.PAID, user, line(p, 1));
        when(orderRepo.findByOrderIdForUpdate("ORD1")).thenReturn(Optional.of(o));
        when(productRepo.findByIdForUpdate(5)).thenReturn(Optional.of(p));

        assertThat(service.cancelOrder("ORD1", "admin@shop.test", true).status()).isEqualTo("CANCELLED");
        assertThat(p.getStockQuantity()).isEqualTo(8);
    }

    // ---------------- admin status updates ----------------

    @Test
    void updateStatus_allowsForwardStepOnAPaidOrder() {
        Order o = existingOrder("ORD1", OrderStatus.PLACED, PaymentStatus.PAID, user);
        when(orderRepo.findByOrderIdForUpdate("ORD1")).thenReturn(Optional.of(o));

        assertThat(service.updateStatus("ORD1", OrderStatus.CONFIRMED).status()).isEqualTo("CONFIRMED");
    }

    @Test
    void updateStatus_legacyOrdersWithoutPaymentStateCanStillBeConfirmed() {
        Order o = existingOrder("ORD1", OrderStatus.PLACED, null, user);
        when(orderRepo.findByOrderIdForUpdate("ORD1")).thenReturn(Optional.of(o));

        assertThat(service.updateStatus("ORD1", OrderStatus.CONFIRMED).status()).isEqualTo("CONFIRMED");
    }

    @Test
    void updateStatus_anUnpaidOrderCannotBeConfirmed() {
        Order o = existingOrder("ORD1", OrderStatus.PLACED, PaymentStatus.PENDING, user);
        when(orderRepo.findByOrderIdForUpdate("ORD1")).thenReturn(Optional.of(o));

        assertThatThrownBy(() -> service.updateStatus("ORD1", OrderStatus.CONFIRMED))
                .isInstanceOf(InvalidOrderStateException.class).hasMessageContaining("paid");
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PLACED);
    }

    @Test
    void updateStatus_rejectsIllegalJump() {
        Order o = existingOrder("ORD1", OrderStatus.PLACED, PaymentStatus.PAID, user);
        when(orderRepo.findByOrderIdForUpdate("ORD1")).thenReturn(Optional.of(o));

        assertThatThrownBy(() -> service.updateStatus("ORD1", OrderStatus.DELIVERED))
                .isInstanceOf(InvalidOrderStateException.class);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PLACED);
    }

    // ---------------- expected delivery date ----------------

    @Test
    void deliveryDate_adminCanSetAFutureDate() {
        Order o = existingOrder("ORD1", OrderStatus.CONFIRMED, PaymentStatus.PAID, user);
        when(orderRepo.findByOrderId("ORD1")).thenReturn(Optional.of(o));
        LocalDate date = LocalDate.now().plusDays(5);

        OrderResponse res = service.setExpectedDeliveryDate("ORD1", date);

        assertThat(o.getExpectedDeliveryDate()).isEqualTo(date);
        assertThat(res.expectedDeliveryDate()).isEqualTo(date);
        verify(events).publishEvent(any(VectorUpsertEvent.class));   // the assistant can now answer "when will it arrive"
    }

    @Test
    void deliveryDate_cannotBeInThePast() {
        Order o = existingOrder("ORD1", OrderStatus.CONFIRMED, PaymentStatus.PAID, user);
        when(orderRepo.findByOrderId("ORD1")).thenReturn(Optional.of(o));

        assertThatThrownBy(() -> service.setExpectedDeliveryDate("ORD1", LocalDate.now().minusDays(1)))
                .isInstanceOf(BadRequestException.class);
        assertThat(o.getExpectedDeliveryDate()).isNull();
    }

    @Test
    void deliveryDate_isRejectedForCancelledOrDeliveredOrders() {
        for (OrderStatus closed : List.of(OrderStatus.CANCELLED, OrderStatus.DELIVERED)) {
            Order o = existingOrder("ORD1", closed, PaymentStatus.PAID, user);
            when(orderRepo.findByOrderId("ORD1")).thenReturn(Optional.of(o));
            assertThatThrownBy(() -> service.setExpectedDeliveryDate("ORD1", LocalDate.now().plusDays(2)))
                    .isInstanceOf(InvalidOrderStateException.class);
        }
    }

    @Test
    void deliveryDate_unknownOrder_isNotFound() {
        when(orderRepo.findByOrderId("NOPE")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.setExpectedDeliveryDate("NOPE", LocalDate.now().plusDays(2)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void response_suggestsADateFromThePincodes_forOpenOrdersOnly() {
        Order open = existingOrder("ORD1", OrderStatus.PLACED, PaymentStatus.PAID, user);
        open.setShippingPincode("515001");
        Order cancelled = existingOrder("ORD2", OrderStatus.CANCELLED, PaymentStatus.REFUNDED, user);
        cancelled.setShippingPincode("515001");
        Order legacy = existingOrder("ORD3", OrderStatus.PLACED, null, user);      // no address on file
        when(orderRepo.findByUser_Email("u@shop.test")).thenReturn(List.of(open, cancelled, legacy));

        List<OrderResponse> responses = service.getOrderResponsesForUser("u@shop.test");

        assertThat(responses.get(0).suggestedDeliveryDate())
                .isEqualTo(DeliveryEstimator.estimate("500001", "515001", LocalDate.now()));
        assertThat(responses.get(1).suggestedDeliveryDate()).isNull();
        assertThat(responses.get(2).suggestedDeliveryDate()).isNull();
        assertThat(responses.get(2).shipping()).isNull();
    }

    // ---------------- unpaid orders expire ----------------

    @Test
    void expireOne_cancelsAnOverdueUnpaidOrder_andReturnsItsStock() {
        Product p = product(5, "Laptop", 7, "100.00");
        Order o = existingOrder("ORD1", OrderStatus.PLACED, PaymentStatus.PENDING, user, line(p, 3));
        o.setPaymentDeadline(Instant.now().minusSeconds(60));
        when(orderRepo.findByOrderIdForUpdate("ORD1")).thenReturn(Optional.of(o));
        when(productRepo.findByIdForUpdate(5)).thenReturn(Optional.of(p));

        assertThat(service.expireOne("ORD1", Instant.now())).isTrue();

        assertThat(o.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(p.getStockQuantity()).isEqualTo(10);
        verify(paymentService).settleOnCancel(o);
    }

    @Test
    void expireOne_leavesOrdersAloneThatAreStillInTimeAlreadyPaidOrNoLongerPlaced() {
        Order inTime = existingOrder("A", OrderStatus.PLACED, PaymentStatus.PENDING, user);
        inTime.setPaymentDeadline(Instant.now().plusSeconds(300));
        Order paid = existingOrder("B", OrderStatus.PLACED, PaymentStatus.PAID, user);
        paid.setPaymentDeadline(Instant.now().minusSeconds(300));
        Order shipped = existingOrder("C", OrderStatus.SHIPPED, PaymentStatus.PENDING, user);
        shipped.setPaymentDeadline(Instant.now().minusSeconds(300));
        for (Order o : List.of(inTime, paid, shipped)) {
            when(orderRepo.findByOrderIdForUpdate(o.getOrderId())).thenReturn(Optional.of(o));
            assertThat(service.expireOne(o.getOrderId(), Instant.now())).isFalse();
        }
        verify(paymentService, never()).settleOnCancel(any());
        assertThat(service.expireOne("MISSING", Instant.now())).isFalse();
    }

    @Test
    void findExpiredOrderIds_asksForPlacedUnpaidOrdersPastTheirDeadline() {
        Instant now = Instant.now();
        Order late = existingOrder("ORD9", OrderStatus.PLACED, PaymentStatus.PENDING, user);
        when(orderRepo.findByStatusAndPaymentStatusAndPaymentDeadlineBefore(OrderStatus.PLACED, PaymentStatus.PENDING, now))
                .thenReturn(List.of(late));

        assertThat(service.findExpiredOrderIds(now)).containsExactly("ORD9");
    }
}

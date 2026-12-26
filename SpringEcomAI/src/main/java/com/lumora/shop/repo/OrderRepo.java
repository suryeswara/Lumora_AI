package com.lumora.shop.repo;

import com.lumora.shop.model.Order;
import com.lumora.shop.model.OrderStatus;
import com.lumora.shop.model.PaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface OrderRepo extends JpaRepository<Order, Long> {

    Optional<Order> findByOrderId(String orderId);

    /** Row lock: payment, cancellation and the expiry job all touch the same order, so they take turns. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from orders o where o.orderId = :orderId")
    Optional<Order> findByOrderIdForUpdate(@Param("orderId") String orderId);

    List<Order> findByStatusAndPaymentStatusAndPaymentDeadlineBefore(
            OrderStatus status, PaymentStatus paymentStatus, Instant deadline);

    // Fetch items, products and owner in one query instead of one query per order (N+1).
    @Override
    @EntityGraph(attributePaths = {"items", "items.product", "user"})
    List<Order> findAll();

    @EntityGraph(attributePaths = {"items", "items.product"})
    List<Order> findByUser_Email(String email);
}

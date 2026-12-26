package com.lumora.shop.repo;

import com.lumora.shop.model.Order;
import com.lumora.shop.model.Payment;
import com.lumora.shop.model.TransactionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PaymentRepo extends JpaRepository<Payment, Long> {
    Optional<Payment> findByIdempotencyKey(String idempotencyKey);
    Optional<Payment> findFirstByOrderAndStatusOrderByCreatedAtDesc(Order order, TransactionStatus status);
}

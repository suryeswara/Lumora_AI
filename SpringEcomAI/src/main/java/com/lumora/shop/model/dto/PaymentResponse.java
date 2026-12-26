package com.lumora.shop.model.dto;

import java.math.BigDecimal;

public record PaymentResponse(
        String paymentId,
        String orderId,
        String status,
        String method,
        BigDecimal amount,
        String currency,
        String message,
        String failureCode,
        String orderPaymentStatus,
        String cardBrand,
        String last4
) {}

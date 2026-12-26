package com.lumora.shop.payment;

public record RefundResult(
        boolean success,
        String refundId,
        String message
) {}

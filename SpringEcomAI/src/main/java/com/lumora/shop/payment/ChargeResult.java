package com.lumora.shop.payment;

public record ChargeResult(
        boolean success,
        String transactionId,
        String failureCode,
        String message,
        String cardBrand,
        String last4
) {
    public static ChargeResult ok(String transactionId, String cardBrand, String last4) {
        return new ChargeResult(true, transactionId, null, "Payment successful", cardBrand, last4);
    }

    public static ChargeResult declined(String failureCode, String message, String cardBrand, String last4) {
        return new ChargeResult(false, null, failureCode, message, cardBrand, last4);
    }
}

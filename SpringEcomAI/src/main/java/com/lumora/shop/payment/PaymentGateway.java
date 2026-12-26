package com.lumora.shop.payment;

import java.math.BigDecimal;

public interface PaymentGateway {
    ChargeResult charge(ChargeRequest request);
    RefundResult refund(String transactionId, BigDecimal amount);
}

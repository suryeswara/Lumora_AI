package com.lumora.shop.payment;

import com.lumora.shop.model.PaymentMethod;
import lombok.ToString;

import java.math.BigDecimal;

/** Payment request passed to the gateway. Card number and CVV are excluded from toString(). */
public record ChargeRequest(
        String orderId,
        BigDecimal amount,
        PaymentMethod method,
        String cardNumber,
        String cardExpiry,
        String cardCvv,
        String upiId
) {
    @Override
    public String toString() {
        return "ChargeRequest[orderId=" + orderId + ", amount=" + amount + ", method=" + method
                + ", cardNumber=***, cardExpiry=***, cardCvv=***, upiId=***]";
    }
}

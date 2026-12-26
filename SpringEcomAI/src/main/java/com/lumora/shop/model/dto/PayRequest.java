package com.lumora.shop.model.dto;

import com.lumora.shop.model.PaymentMethod;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record PayRequest(
        @NotBlank(message = "Order ID is required") String orderId,
        @NotNull(message = "Choose a payment method") PaymentMethod method,
        @Pattern(regexp = "^$|^[0-9 ]{12,23}$", message = "Enter a valid card number") String cardNumber,
        @Pattern(regexp = "^$|^(0[1-9]|1[0-2])/[0-9]{2}$", message = "Use MM/YY format") String cardExpiry,
        @Pattern(regexp = "^$|^[0-9]{3,4}$", message = "Enter a 3 or 4 digit CVV") String cardCvv,
        String upiId
) {
    @Override
    public String toString() {
        return "PayRequest[orderId=" + orderId + ", method=" + method + ", cardNumber=***, cardExpiry=***, cardCvv=***]";
    }
}

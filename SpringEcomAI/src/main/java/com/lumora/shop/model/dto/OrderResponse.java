package com.lumora.shop.model.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record OrderResponse(
        String orderId,
        String customerName,
        String email,
        String status,
        LocalDate orderDate,
        List<OrderItemResponse> items,
        BigDecimal total,
        ShippingAddress shipping,
        String paymentStatus,
        String paymentMethod,
        String paymentReference,
        Instant paymentDeadline,
        LocalDate expectedDeliveryDate,   // the date the admin sent to the customer
        LocalDate suggestedDeliveryDate   // an estimate from the pincodes, to help the admin choose
) {}

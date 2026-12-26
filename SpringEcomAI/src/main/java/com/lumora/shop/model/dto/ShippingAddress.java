package com.lumora.shop.model.dto;

public record ShippingAddress(
        String phone,
        String line1,
        String line2,
        String city,
        String state,
        String pincode
) {}

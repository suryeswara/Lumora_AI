package com.lumora.shop.model.dto;

public record ProfileResponse(
        String fullName,
        String email,
        String phone,
        String addressLine1,
        String addressLine2,
        String city,
        String state,
        String pincode
) {}

package com.lumora.shop.model.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Safe customer summary for the admin dashboard (never exposes password hashes). */
public record CustomerSummary(
        Long id,
        String fullName,
        String email,
        String phone,
        String addressLine1,
        String addressLine2,
        String city,
        String state,
        String pincode,
        LocalDateTime createdAt,
        int orderCount,
        BigDecimal totalSpent
) {}

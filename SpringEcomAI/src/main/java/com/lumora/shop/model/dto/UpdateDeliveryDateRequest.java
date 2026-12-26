package com.lumora.shop.model.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

public record UpdateDeliveryDateRequest(
        @NotNull(message = "Choose an expected delivery date") LocalDate expectedDeliveryDate
) {}

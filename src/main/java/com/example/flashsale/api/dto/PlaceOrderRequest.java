package com.example.flashsale.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Sizes match the {@code orders} table columns. */
public record PlaceOrderRequest(
        @NotBlank @Size(max = 64) String userId,
        @NotBlank @Size(max = 64) String productId) {
}

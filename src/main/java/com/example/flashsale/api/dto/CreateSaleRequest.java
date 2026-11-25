package com.example.flashsale.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record CreateSaleRequest(
        @NotBlank @Size(max = 64) String productId,
        @NotNull @PositiveOrZero Integer stock) {
}

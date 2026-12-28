package com.springboot.api.expensetracker.pricewatch;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** A price the user saw for the item after buying it. */
public record SeenPriceRequest(
        @NotNull(message = "Price is required")
        @DecimalMin(value = "0.01", message = "Price must be more than 0")
        @DecimalMax(value = "10000000", message = "Price is too large")
        @Digits(integer = 8, fraction = 2, message = "Use at most 2 decimals")
        BigDecimal price) {
}

package com.springboot.api.expensetracker.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** Monthly limit for a category. An amount of 0 removes the budget. */
public record BudgetDto(
        @NotBlank(message = "Category is required") String category,
        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0", message = "Amount can't be negative")
        @DecimalMax(value = "10000000", message = "Amount is too large")
        @Digits(integer = 8, fraction = 2, message = "Use at most 2 decimals")
        BigDecimal amount) {
}

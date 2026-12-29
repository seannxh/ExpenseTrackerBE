package com.springboot.api.expensetracker.progress;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

public record GoalRequest(
        @NotBlank(message = "Name your goal") @Size(max = MAX_TITLE, message = "Name is too long") String title,
        @NotNull(message = "Enter a target")
        @DecimalMin(value = "1", message = "Target must be at least $1")
        @DecimalMax(value = "9999999999.99", message = "Target is too large")
        @Digits(integer = 10, fraction = 2, message = "Target can have at most 2 decimal places") BigDecimal targetAmount,
        @DecimalMin(value = "0", message = "Saved can't be negative")
        @DecimalMax(value = "9999999999.99", message = "Saved is too large")
        @Digits(integer = 10, fraction = 2, message = "Saved can have at most 2 decimal places") BigDecimal savedAmount,
        @Size(max = 255, message = "Picture link is too long")
        @Pattern(regexp = "^$|^https://\\S+$|^preset:[a-z]{1,20}$", message = "Picture link must start with https://")
        String imageUrl) {

    public static final int MAX_TITLE = 80;
}

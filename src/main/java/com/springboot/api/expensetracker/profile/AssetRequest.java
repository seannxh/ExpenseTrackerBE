package com.springboot.api.expensetracker.profile;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

/** Adding or editing an asset. Loan fields only apply to homes and cars, and the address only to homes. */
public record AssetRequest(
        @NotNull(message = "Pick a type") AssetType type,
        @NotBlank(message = "Give it a name") @Size(max = MAX_NAME, message = "Name is too long") String name,
        @NotNull(message = "Enter a value")
        @DecimalMin(value = "0", message = "Value can't be negative")
        @DecimalMax(value = "9999999999.99", message = "Value is too large")
        @Digits(integer = 10, fraction = 2, message = "Value can have at most 2 decimal places") BigDecimal value,
        Boolean showOnProfile,
        @Size(max = MAX_ADDRESS, message = "Address is too long") String address,
        @DecimalMin(value = "0", message = "Loan balance can't be negative")
        @DecimalMax(value = "9999999999.99", message = "Loan balance is too large")
        @Digits(integer = 10, fraction = 2, message = "Loan balance can have at most 2 decimal places") BigDecimal loanBalance,
        @DecimalMin(value = "0", message = "Interest rate must be between 0 and 100")
        @DecimalMax(value = "100", message = "Interest rate must be between 0 and 100")
        @Digits(integer = 3, fraction = 3, message = "Interest rate can have at most 3 decimal places") BigDecimal interestRate,
        @Min(value = 0, message = "Payments left can't be negative")
        @Max(value = 1200, message = "Payments left is too large") Integer paymentsLeft,
        @DecimalMin(value = "0", message = "Monthly payment can't be negative")
        @DecimalMax(value = "9999999999.99", message = "Monthly payment is too large")
        @Digits(integer = 10, fraction = 2, message = "Monthly payment can have at most 2 decimal places") BigDecimal monthlyPayment,
        @Min(value = 1900, message = "Year must be 1900 or later")
        @Max(value = 2100, message = "Year must be 2100 or earlier") Integer purchaseYear,
        @Size(max = 255, message = "Photo link is too long")
        @Pattern(regexp = "^$|^https://\\S+$", message = "Photo link must start with https://") String imageUrl,
        @Size(max = 30, message = "Color is too long") String color) {

    public static final int MAX_NAME = 80;
    public static final int MAX_ADDRESS = 200;
}

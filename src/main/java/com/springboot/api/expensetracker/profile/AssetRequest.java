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
        @Size(max = 30, message = "Color is too long") String color,
        @Min(value = 0, message = "Bedrooms can't be negative") @Max(value = 50, message = "Bedrooms is too large") Integer bedrooms,
        @DecimalMin(value = "0", message = "Bathrooms can't be negative") @DecimalMax(value = "50", message = "Bathrooms is too large")
        @Digits(integer = 2, fraction = 1, message = "Bathrooms can have one decimal place, like 2.5") BigDecimal bathrooms,
        @Min(value = 100, message = "Square feet must be at least 100") @Max(value = 100000, message = "Square feet is too large") Integer squareFeet,
        @Min(value = 1, message = "Loan term must be 1 to 50 years") @Max(value = 50, message = "Loan term must be 1 to 50 years") Integer loanTermYears,
        @DecimalMin(value = "0", message = "Amount borrowed can't be negative")
        @DecimalMax(value = "9999999999.99", message = "Amount borrowed is too large")
        @Digits(integer = 10, fraction = 2, message = "Amount borrowed can have at most 2 decimal places") BigDecimal loanOriginal,
        @PastOrPresent(message = "The loan's start can't be in the future") java.time.LocalDate loanStart,
        @Size(max = 60, message = "Coin is too long") @Pattern(regexp = "^$|^[a-z0-9-]+$", message = "Pick a coin from the list") String coinId,
        @Size(max = 20, message = "Symbol is too long") String coinSymbol,
        @DecimalMin(value = "0", message = "Amount can't be negative")
        @Digits(integer = 18, fraction = 10, message = "Amount can have at most 10 decimal places") BigDecimal quantity,
        @DecimalMin(value = "0", message = "What you paid can't be negative")
        @DecimalMax(value = "9999999999.99", message = "What you paid is too large")
        @Digits(integer = 10, fraction = 2, message = "What you paid can have at most 2 decimal places") BigDecimal costBasis,
        @Size(max = 120, message = "Wallet address is too long") String walletAddress,
        @Size(max = 20, message = "Pick a network from the list") String walletChain,
        @Size(max = 120, message = "Street is too long") String street,
        @Size(max = 30, message = "Unit is too long") String unit,
        @Size(max = 80, message = "City is too long") String city,
        @Pattern(regexp = "^$|^[A-Za-z]{2}$", message = "State should be two letters, like TX") String state,
        @Pattern(regexp = "^$|^\\d{5}(-\\d{4})?$", message = "Zip code should be 5 digits") String zip,
        HomeType homeType) {

    public static final int MAX_NAME = 80;
    public static final int MAX_ADDRESS = 200;
}

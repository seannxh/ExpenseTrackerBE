package com.springboot.api.expensetracker.community;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Body for creating or editing a deal post. {@link DealService} trims text and checks the rules that span fields. */
public record DealPostRequest(
        @NotBlank(message = "Title is required") @Size(max = MAX_TITLE, message = "Title is too long") String title,
        @Size(max = MAX_BODY, message = "Details are too long") String body,
        @NotBlank(message = "Category is required") String category,
        @NotBlank(message = "Store is required") @Size(max = MAX_STORE, message = "Store name is too long") String store,
        @Size(max = MAX_URL, message = "Link is too long") String url,
        @DecimalMin(value = "0", message = "Price can't be negative")
        @DecimalMax(value = "1000000", message = "Price is too large")
        @Digits(integer = 7, fraction = 2, message = "Use at most 2 decimals")
        BigDecimal price,
        @NotNull(message = "Say whether the deal is online or in store") DealChannel channel,
        @Size(max = MAX_CITY, message = "City is too long") String city,
        @Size(max = MAX_URL, message = "Video link is too long") String videoUrl,
        LocalDate expiresOn) {

    public static final int MAX_TITLE = 120;
    public static final int MAX_BODY = 2000;
    public static final int MAX_STORE = 100;
    public static final int MAX_URL = 500;
    public static final int MAX_CITY = 100;
}

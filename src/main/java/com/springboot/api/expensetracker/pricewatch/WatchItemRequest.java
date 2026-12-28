package com.springboot.api.expensetracker.pricewatch;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Start watching an item. With expenseId, any field left out is copied from that expense (its title becomes the
 * store). Without it, name, store, pricePaid and purchasedOn are required. returnBy is guessed when left out.
 */
public record WatchItemRequest(
        Long expenseId,
        @Size(max = 200, message = "Name is too long") String name,
        @Size(max = 100, message = "Store is too long") String store,
        @DecimalMin(value = "0.01", message = "Price must be more than 0")
        @DecimalMax(value = "10000000", message = "Price is too large")
        @Digits(integer = 8, fraction = 2, message = "Use at most 2 decimals")
        BigDecimal pricePaid,
        @PastOrPresent(message = "Purchase date can't be in the future") LocalDate purchasedOn,
        LocalDate returnBy) {
}

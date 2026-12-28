package com.springboot.api.expensetracker.pricewatch;

import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Digits;
import javax.validation.constraints.PastOrPresent;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Start watching an item. With expenseId, any field left out is copied from that expense (its title becomes the
 * store). Without it, name, store, pricePaid and purchasedOn are required. returnBy is guessed when left out.
 * productUrl or sku lets Ledgerly check the price on its own, where a price source covers the store.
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
        LocalDate returnBy,
        @Size(max = 500, message = "Link is too long")
        @Pattern(regexp = "^https?://\\S+$", message = "Use a full link that starts with https://")
        String productUrl,
        @Pattern(regexp = "^[0-9]{4,12}$", message = "A product number is 4 to 12 digits")
        String sku) {
}

package com.springboot.api.expensetracker.pricewatch;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * @param claimBy      last day to get the difference back: the price-adjust date if still open, else the return date
 * @param claimHow     PRICE_ADJUST (ask the store for the difference), RETURN (return and buy again) or CLOSED
 * @param savings      pricePaid minus the lowest price seen, when that is a drop; otherwise 0
 * @param claimable    true when there is a drop and claimBy hasn't passed
 * @param autoChecked  true when a connected price source checks this item every day
 */
public record WatchedItemResponse(
        Long id,
        Long expenseId,
        String name,
        String store,
        String productUrl,
        String sku,
        java.time.Instant lastCheckedAt,
        boolean autoChecked,
        BigDecimal pricePaid,
        LocalDate purchasedOn,
        LocalDate returnBy,
        LocalDate priceAdjustBy,
        BigDecimal lowestSeenPrice,
        LocalDate claimBy,
        String claimHow,
        BigDecimal savings,
        boolean claimable) {
}

package com.springboot.api.expensetracker.alerts;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A charge that repeats every month, and when it should come next. */
public record Subscription(String title, BigDecimal amount, String category, LocalDate lastCharged, LocalDate nextCharge) {

    /** The name rows are grouped by, so "Netflix" and "NETFLIX " are one subscription. */
    public String key() {
        return SubscriptionDetector.key(title);
    }
}

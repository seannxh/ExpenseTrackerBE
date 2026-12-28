package com.springboot.api.expensetracker.dto;

import java.time.LocalDate;

/**
 * Filters for listing expenses. Any of them may be null.
 * <ul>
 *   <li>sort: "desc" (newest first, the default), "asc" (oldest first), "amount_desc" (largest first) or
 *       "amount_asc" (smallest first).</li>
 *   <li>search: matches title or category, ignoring case.</li>
 *   <li>category: one exact category, ignoring case.</li>
 * </ul>
 */
public record ExpenseFilter(LocalDate startDate, LocalDate endDate, String sort, String search, String category) {

    public ExpenseFilter(LocalDate startDate, LocalDate endDate, String sort, String search) {
        this(startDate, endDate, sort, search, null);
    }
}

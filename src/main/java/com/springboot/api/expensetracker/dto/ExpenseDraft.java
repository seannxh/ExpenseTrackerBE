package com.springboot.api.expensetracker.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * An expense the AI assistant prepared but did NOT save.
 * The frontend shows it with Confirm / Cancel; Confirm posts it to {@code POST /api/expenses/create}.
 */
public record ExpenseDraft(String title, BigDecimal amount, String category, LocalDate date) {
}

package com.springboot.api.expensetracker.dto;

import java.time.LocalDate;

/** sort is "asc" or "desc" by date (default desc); search matches title or category, case-insensitively. */
public record ExpenseFilter(LocalDate startDate, LocalDate endDate, String sort, String search) {
}

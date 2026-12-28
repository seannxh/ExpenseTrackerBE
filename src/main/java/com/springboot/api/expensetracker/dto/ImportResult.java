package com.springboot.api.expensetracker.dto;

import java.util.List;

/** @param skipped rows already in the ledger (same date, amount and title) */
public record ImportResult(List<ExpenseResponse> added, int skipped) {
}

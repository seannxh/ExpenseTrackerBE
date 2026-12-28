package com.springboot.api.expensetracker.dto;

/**
 * What was read from a receipt photo. Nothing is saved by the scan itself.
 *
 * @param expense     ready to post to {@code /api/expenses/create}
 * @param needsReview true when the date was not legible, so today's date was assumed
 */
public record ReceiptScan(ExpenseDraft expense, boolean needsReview) {
}

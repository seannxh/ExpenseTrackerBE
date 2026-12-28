package com.springboot.api.expensetracker.model;

/**
 * What a saved row means for the user's money.
 *
 * <p>Amounts are always stored as positive numbers. The kind decides the direction: an expense adds to spending, a
 * refund takes money back off it in the same category it was bought in, and income is money received, which is never
 * counted as spending.
 */
public enum EntryKind {
    EXPENSE,
    REFUND,
    INCOME;

    /** Rows saved before refunds existed have no kind, and they were all expenses. */
    public static EntryKind orDefault(EntryKind kind) {
        return kind == null ? EXPENSE : kind;
    }

    /** Money coming in, either back from a purchase or received. */
    public boolean isMoneyIn() {
        return this != EXPENSE;
    }
}

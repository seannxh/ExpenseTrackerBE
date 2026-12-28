package com.springboot.api.expensetracker.model;

/**
 * What a saved row means for the user's money.
 *
 * <p>Amounts are always stored as positive numbers. The kind decides the direction: an expense adds to spending and a
 * refund takes money back off it, in the same category it was bought in.
 */
public enum EntryKind {
    EXPENSE,
    REFUND;

    /** Rows saved before refunds existed have no kind, and they were all expenses. */
    public static EntryKind orDefault(EntryKind kind) {
        return kind == null ? EXPENSE : kind;
    }
}

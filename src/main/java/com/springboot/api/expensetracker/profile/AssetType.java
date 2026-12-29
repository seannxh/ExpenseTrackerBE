package com.springboot.api.expensetracker.profile;

/** What an asset or debt is. A debt's value is what is still owed, so it comes off net worth. */
public enum AssetType {
    CASH,
    RETIREMENT,
    INVESTMENT,
    VEHICLE,
    HOME,
    OTHER,
    CREDIT_CARD,
    LOAN;

    public boolean isDebt() {
        return this == CREDIT_CARD || this == LOAN;
    }

    /** Homes and cars can carry a loan against them. */
    public boolean canHaveLoan() {
        return this == HOME || this == VEHICLE;
    }
}

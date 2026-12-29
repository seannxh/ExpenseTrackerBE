package com.springboot.api.expensetracker.profile;

/** The kinds of home RentCast prices differently. {@link #label} is the exact name RentCast expects. */
public enum HomeType {
    SINGLE_FAMILY("Single Family"),
    TOWNHOUSE("Townhouse"),
    CONDO("Condo"),
    MULTI_FAMILY("Multi-Family"),
    MANUFACTURED("Manufactured"),
    APARTMENT("Apartment"),
    LAND("Land");

    private final String label;

    HomeType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}

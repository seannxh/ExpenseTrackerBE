package com.springboot.api.expensetracker.profile;

/**
 * Where an asset's value comes from. Everything is entered by hand for now. A later Plaid Investments or
 * Liabilities sync would create rows with source PLAID and the Plaid account id in {@code externalId}, and refresh
 * their values on each sync instead of asking the user.
 */
public enum AssetSource {
    MANUAL,
    PLAID
}

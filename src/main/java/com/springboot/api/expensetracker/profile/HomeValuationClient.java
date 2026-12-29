package com.springboot.api.expensetracker.profile;

import java.math.BigDecimal;
import java.util.Optional;

/** Looks up what a home is likely worth from its address. */
public interface HomeValuationClient {

    record Estimate(BigDecimal value, BigDecimal low, BigDecimal high) {
    }

    /** False until the provider's API key is set, so the app can say so instead of failing. */
    boolean isConfigured();

    /** Empty when the provider has no estimate for that address. */
    Optional<Estimate> estimate(String address);
}

package com.springboot.api.expensetracker.profile;

import java.math.BigDecimal;
import java.util.Optional;

/** Looks up what a home is likely worth from its address. */
public interface HomeValuationClient {

    record Estimate(BigDecimal value, BigDecimal low, BigDecimal high, String matchedAddress) {
    }

    /** The address and whatever details the owner gave; nulls are left out of the request. */
    record Property(String address, Integer bedrooms, BigDecimal bathrooms, Integer squareFeet, HomeType homeType) {
    }

    /** False until the provider's API key is set, so the app can say so instead of failing. */
    boolean isConfigured();

    /** Why a lookup failed, worded for the person who pressed the button. */
    class LookupFailed extends RuntimeException {
        public enum Reason { KEY_REJECTED, LIMIT_REACHED, UNAVAILABLE }

        private final Reason reason;

        public LookupFailed(Reason reason, String detail) {
            super(detail);
            this.reason = reason;
        }

        public Reason reason() {
            return reason;
        }
    }

    /** Empty when the provider has no estimate for that address. Throws {@link LookupFailed} otherwise. */
    Optional<Estimate> estimate(Property property);
}

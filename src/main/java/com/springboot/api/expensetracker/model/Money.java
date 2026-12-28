package com.springboot.api.expensetracker.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.function.Function;

/**
 * Money is always a {@link BigDecimal} with 2 decimal places (cents), never a double. A double can't hold 0.10
 * exactly, so sums drift by fractions of a cent; BigDecimal adds cents exactly.
 */
public final class Money {

    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    private Money() {
    }

    /** Rounds to cents (half up, the way receipts round). Null stays null. */
    public static BigDecimal of(BigDecimal amount) {
        return amount == null ? null : amount.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Whatever number the database or a JSON parser handed back, as cents. Goes through the number's text so a
     * double such as 19.99 becomes exactly 19.99, not 19.989999999999998436805981327779591083526611328125.
     */
    public static BigDecimal of(Number amount) {
        if (amount == null) {
            return null;
        }
        if (amount instanceof BigDecimal d) {
            return of(d);
        }
        return of(new BigDecimal(amount.toString()));
    }

    public static <T> BigDecimal sum(Collection<T> items, Function<T, BigDecimal> amount) {
        return items.stream().map(amount).reduce(ZERO, BigDecimal::add);
    }

    /** part as a percentage of whole, to 2 places; 0 when whole is 0. Percentages are not money, so this is a double. */
    public static double percent(BigDecimal part, BigDecimal whole) {
        if (whole.signum() == 0) {
            return 0;
        }
        return part.multiply(BigDecimal.valueOf(100)).divide(whole, 2, RoundingMode.HALF_UP).doubleValue();
    }
}

package com.springboot.api.expensetracker.alerts;

import com.springboot.api.expensetracker.model.EntryKind;
import com.springboot.api.expensetracker.model.ExpenseModel;
import com.springboot.api.expensetracker.model.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Finds subscriptions in a user's expenses: the same charge, at about the same price, about a month apart.
 *
 * <p>Pure logic with no database, so it is easy to test. Housing is left out because rent isn't something people
 * forget about or cancel.
 */
public final class SubscriptionDetector {

    /** How far back to look. Two monthly charges always fit. */
    public static final int LOOKBACK_DAYS = 100;
    private static final int MIN_GAP_DAYS = 26;
    private static final int MAX_GAP_DAYS = 35;
    /** Prices can move a little (tax, a small raise) and still be the same subscription. */
    private static final BigDecimal PRICE_TOLERANCE = new BigDecimal("0.10");
    private static final Set<String> NOT_SUBSCRIPTIONS = Set.of("Rent", "Mortgage");

    private SubscriptionDetector() {
    }

    /** Subscriptions whose next charge falls between today and today + withinDays, soonest first. */
    public static List<Subscription> upcoming(List<ExpenseModel> rows, LocalDate today, int withinDays) {
        Map<String, List<ExpenseModel>> byTitle = new HashMap<>();
        for (ExpenseModel e : rows) {
            if (e.getKind() == EntryKind.EXPENSE && e.getTitle() != null && e.getAmount() != null && e.getDate() != null
                    && !NOT_SUBSCRIPTIONS.contains(e.getCategory())) {
                byTitle.computeIfAbsent(key(e.getTitle()), k -> new ArrayList<>()).add(e);
            }
        }
        List<Subscription> found = new ArrayList<>();
        for (List<ExpenseModel> charges : byTitle.values()) {
            charges.sort(Comparator.comparing(ExpenseModel::getDate).thenComparing(ExpenseModel::getId,
                    Comparator.nullsFirst(Comparator.naturalOrder())));
            if (charges.size() < 2) {
                continue;
            }
            ExpenseModel previous = charges.get(charges.size() - 2);
            ExpenseModel last = charges.get(charges.size() - 1);
            long gap = ChronoUnit.DAYS.between(previous.getDate(), last.getDate());
            boolean monthly = gap >= MIN_GAP_DAYS && gap <= MAX_GAP_DAYS;
            boolean samePrice = last.getAmount().subtract(previous.getAmount()).abs()
                    .compareTo(last.getAmount().multiply(PRICE_TOLERANCE)) <= 0;
            LocalDate next = nextCharge(previous.getDate(), last.getDate());
            long until = ChronoUnit.DAYS.between(today, next);
            if (monthly && samePrice && until >= 0 && until <= withinDays) {
                found.add(new Subscription(last.getTitle().trim(), Money.of(last.getAmount()), last.getCategory(), last.getDate(), next));
            }
        }
        found.sort(Comparator.comparing(Subscription::nextCharge).thenComparing(Subscription::title));
        return found;
    }

    static String key(String title) {
        return title.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * A month after the last charge, on the billing day. A plan billed on the 31st is charged on the 30th in a
     * 30-day month, so when the last charge sat on the month's last day, the earlier charge shows the real day.
     */
    static LocalDate nextCharge(LocalDate previous, LocalDate last) {
        LocalDate next = last.plusMonths(1);
        boolean shortened = last.getDayOfMonth() == last.lengthOfMonth() && previous.getDayOfMonth() > last.getDayOfMonth();
        if (!shortened) {
            return next;
        }
        return next.withDayOfMonth(Math.min(previous.getDayOfMonth(), next.lengthOfMonth()));
    }
}

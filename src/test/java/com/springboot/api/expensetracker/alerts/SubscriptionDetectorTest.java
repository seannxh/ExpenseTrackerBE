package com.springboot.api.expensetracker.alerts;

import com.springboot.api.expensetracker.model.EntryKind;
import com.springboot.api.expensetracker.model.ExpenseModel;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SubscriptionDetectorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);
    private long ids;

    private ExpenseModel row(String title, double amount, String date, String category) {
        ExpenseModel e = new ExpenseModel();
        e.setId(++ids);
        e.setTitle(title);
        e.setAmount(BigDecimal.valueOf(amount));
        e.setDate(LocalDate.parse(date));
        e.setCategory(category);
        return e;
    }

    @Test
    void findsAMonthlyChargeAndPredictsTheNextOne() {
        List<Subscription> found = SubscriptionDetector.upcoming(List.of(
                row("Netflix", 15.49, "2026-10-30", "Subscriptions"),
                row("NETFLIX ", 15.49, "2026-11-30", "Subscriptions")), TODAY, 31);
        assertEquals(1, found.size());
        assertEquals(LocalDate.of(2026, 12, 30), found.get(0).nextCharge());
        assertEquals(new BigDecimal("15.49"), found.get(0).amount());
    }

    @Test
    void ignoresOneOffsPriceJumpsWrongSpacingRentAndRefunds() {
        ExpenseModel refundA = row("Spotify", 11.99, "2026-10-29", "Subscriptions");
        ExpenseModel refundB = row("Spotify", 11.99, "2026-11-29", "Subscriptions");
        refundA.setKind(EntryKind.REFUND);
        refundB.setKind(EntryKind.REFUND);
        List<ExpenseModel> rows = new ArrayList<>(List.of(
                row("Concert", 80, "2026-12-01", "Entertainment"),
                row("Gym", 30, "2026-10-29", "Gym"), row("Gym", 60, "2026-11-29", "Gym"),
                row("Coffee", 5, "2026-11-20", "Dining Out"), row("Coffee", 5, "2026-11-29", "Dining Out"),
                row("Apartment", 1800, "2026-11-01", "Rent"), row("Apartment", 1800, "2026-12-01", "Rent"),
                refundA, refundB));
        assertTrue(SubscriptionDetector.upcoming(rows, TODAY, 31).isEmpty());
    }

    @Test
    void leavesOutAChargeThatAlreadyPassed() {
        assertTrue(SubscriptionDetector.upcoming(List.of(
                row("Hulu", 9.99, "2026-09-20", "Subscriptions"),
                row("Hulu", 9.99, "2026-10-20", "Subscriptions")), TODAY, 31).isEmpty());
    }

    @Test
    void aPlanBilledOnThe31stComesBackOnThe31st() {
        assertEquals(LocalDate.of(2026, 12, 31),
                SubscriptionDetector.nextCharge(LocalDate.of(2026, 10, 31), LocalDate.of(2026, 11, 30)));
        assertEquals(LocalDate.of(2027, 2, 28),
                SubscriptionDetector.nextCharge(LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 31)));
        assertEquals(LocalDate.of(2026, 12, 5),
                SubscriptionDetector.nextCharge(LocalDate.of(2026, 10, 5), LocalDate.of(2026, 11, 5)));
    }
}

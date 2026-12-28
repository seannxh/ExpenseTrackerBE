package com.springboot.api.expensetracker.dto;

import java.time.LocalDate;
import java.util.List;

public record DashboardSummary(
        LocalDate startDate,
        LocalDate endDate,
        double totalSpent,
        long expenseCount,
        double averagePerExpense,
        List<CategoryTotal> byCategory,
        List<MonthlyTotal> monthly,
        PreviousPeriod previousPeriod,
        /** Money received in the range. Never part of totalSpent. */
        double totalIncome) {

    public record CategoryTotal(String category, double total, double percentage) {
    }

    /** month is yyyy-MM; months with no spending are present with total 0. */
    public record MonthlyTotal(String month, double total) {
    }

    /** The equally long period immediately before startDate. changePercent is null when it had no spending. */
    public record PreviousPeriod(LocalDate startDate, LocalDate endDate, double totalSpent,
                                 double changeAmount, Double changePercent) {
    }
}

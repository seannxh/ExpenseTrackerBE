package com.springboot.api.expensetracker.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record DashboardSummary(
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal totalSpent,
        long expenseCount,
        BigDecimal averagePerExpense,
        List<CategoryTotal> byCategory,
        List<MonthlyTotal> monthly,
        PreviousPeriod previousPeriod,
        /** Money received in the range. Never part of totalSpent. */
        BigDecimal totalIncome) {

    public record CategoryTotal(String category, BigDecimal total, double percentage) {
    }

    /** month is yyyy-MM; months with no spending are present with total 0. */
    public record MonthlyTotal(String month, BigDecimal total) {
    }

    /** The equally long period immediately before startDate. changePercent is null when it had no spending. */
    public record PreviousPeriod(LocalDate startDate, LocalDate endDate, BigDecimal totalSpent,
                                 BigDecimal changeAmount, Double changePercent) {
    }
}

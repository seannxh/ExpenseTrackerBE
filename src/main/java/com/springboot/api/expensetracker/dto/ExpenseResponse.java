package com.springboot.api.expensetracker.dto;

import com.springboot.api.expensetracker.model.EntryKind;
import com.springboot.api.expensetracker.model.ExpenseModel;
import com.springboot.api.expensetracker.model.Money;

import java.math.BigDecimal;
import java.time.LocalDate;

/** amount is always positive; kind says whether it was spent (EXPENSE), came back (REFUND) or was received (INCOME). */
public record ExpenseResponse(Long id, String title, BigDecimal amount, String category, LocalDate date, EntryKind kind) {
    public static ExpenseResponse from(ExpenseModel e) {
        return new ExpenseResponse(e.getId(), e.getTitle(), Money.of(e.getAmount()), e.getCategory(), e.getDate(), e.getKind());
    }
}

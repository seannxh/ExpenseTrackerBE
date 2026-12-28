package com.springboot.api.expensetracker.dto;

import com.springboot.api.expensetracker.model.EntryKind;
import com.springboot.api.expensetracker.model.ExpenseModel;

import java.time.LocalDate;

/** amount is always positive; kind says whether it was spent (EXPENSE), came back (REFUND) or was received (INCOME). */
public record ExpenseResponse(Long id, String title, Double amount, String category, LocalDate date, EntryKind kind) {
    public static ExpenseResponse from(ExpenseModel e) {
        return new ExpenseResponse(e.getId(), e.getTitle(), e.getAmount(), e.getCategory(), e.getDate(), e.getKind());
    }
}

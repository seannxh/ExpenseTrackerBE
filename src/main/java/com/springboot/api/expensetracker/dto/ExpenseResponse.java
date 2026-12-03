package com.springboot.api.expensetracker.dto;

import com.springboot.api.expensetracker.model.ExpenseModel;

import java.time.LocalDate;

public record ExpenseResponse(Long id, String title, Double amount, String category, LocalDate date) {
    public static ExpenseResponse from(ExpenseModel e) {
        return new ExpenseResponse(e.getId(), e.getTitle(), e.getAmount(), e.getCategory(), e.getDate());
    }
}

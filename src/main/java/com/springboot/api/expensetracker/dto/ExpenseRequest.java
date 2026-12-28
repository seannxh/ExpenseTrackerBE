package com.springboot.api.expensetracker.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.springboot.api.expensetracker.model.EntryKind;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Create/update body. Unknown fields (id, user, ...) are ignored so clients cannot set ownership. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ExpenseRequest(
        @NotBlank(message = "Title is required")
        @Size(max = 255, message = "Title must be at most 255 characters")
        String title,

        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
        @DecimalMax(value = "1000000000", message = "Amount is too large")
        BigDecimal amount,

        @NotBlank(message = "Category is required")
        @Size(max = 100, message = "Category is too long")
        String category,

        @NotNull(message = "Date is required (yyyy-MM-dd)")
        @JsonDeserialize(using = LenientLocalDateDeserializer.class)
        LocalDate date,

        /** EXPENSE, REFUND or INCOME. Left out on a new row, it is an expense, so older clients keep working. */
        EntryKind kind) {

    public ExpenseRequest(String title, BigDecimal amount, String category, LocalDate date) {
        this(title, amount, category, date, EntryKind.EXPENSE);
    }

    public EntryKind kindOrDefault() {
        return EntryKind.orDefault(kind);
    }
}

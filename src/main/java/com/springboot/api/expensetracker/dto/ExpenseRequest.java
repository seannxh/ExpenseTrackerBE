package com.springboot.api.expensetracker.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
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
        Double amount,

        @NotBlank(message = "Category is required")
        @Size(max = 100, message = "Category is too long")
        String category,

        @NotNull(message = "Date is required (yyyy-MM-dd)")
        @JsonDeserialize(using = LenientLocalDateDeserializer.class)
        LocalDate date,

        /** Money back. The amount is still sent as a positive number and stored as a negative one. */
        Boolean refund) {

    public double signedAmount() {
        return Boolean.TRUE.equals(refund) ? -amount : amount;
    }
}

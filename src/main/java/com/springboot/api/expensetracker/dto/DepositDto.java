package com.springboot.api.expensetracker.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.springboot.api.expensetracker.model.Deposit;

import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Digits;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Money received, as sent and returned. The id is ignored when creating. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DepositDto(
        Long id,

        @NotBlank(message = "Title is required")
        @Size(max = 255, message = "Title must be at most 255 characters")
        String title,

        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
        @DecimalMax(value = "1000000000", message = "Amount is too large")
        @Digits(integer = 10, fraction = 2, message = "Use at most two decimal places")
        BigDecimal amount,

        @NotNull(message = "Kind is required")
        @Pattern(regexp = "Pay|Deposit|Interest|Tax refund|Other", message = "Unknown kind of money in")
        String kind,

        @NotNull(message = "Date is required (yyyy-MM-dd)")
        LocalDate date) {

    public static DepositDto from(Deposit d) {
        return new DepositDto(d.getId(), d.getTitle(), d.getAmount(), d.getKind(), d.getDate());
    }
}

package com.springboot.api.expensetracker.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

public record ImportRequest(
        @NotEmpty(message = "There is nothing to import")
        @Size(max = 1000, message = "Import at most 1000 expenses at a time")
        List<@Valid ExpenseRequest> expenses) {
}

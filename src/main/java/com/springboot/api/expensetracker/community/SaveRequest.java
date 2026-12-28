package com.springboot.api.expensetracker.community;

import jakarta.validation.constraints.NotNull;

public record SaveRequest(@NotNull(message = "Say whether to save it") Boolean saved) {
}

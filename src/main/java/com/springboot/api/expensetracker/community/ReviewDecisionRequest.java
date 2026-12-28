package com.springboot.api.expensetracker.community;

import javax.validation.constraints.NotNull;

public record ReviewDecisionRequest(@NotNull(message = "Pick restore or remove") ReviewService.Action action) {
}

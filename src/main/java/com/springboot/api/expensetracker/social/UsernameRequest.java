package com.springboot.api.expensetracker.social;

import jakarta.validation.constraints.NotBlank;

public record UsernameRequest(@NotBlank(message = "Pick a username") String username) {
}

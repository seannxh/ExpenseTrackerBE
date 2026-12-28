package com.springboot.api.expensetracker.social;

import javax.validation.constraints.NotBlank;

public record FriendRequestBody(@NotBlank(message = "Who do you want to add?") String username) {
}

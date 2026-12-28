package com.springboot.api.expensetracker.social;

/** Answer to "can I have this username?". {@code message} says why not, and is null when it's free. */
public record UsernameCheckResponse(String username, boolean available, String message) {
}

package com.springboot.api.expensetracker.social;

import java.util.List;

/**
 * Messages with one person, oldest first.
 *
 * @param canMessage false once you're no longer friends; the history stays readable
 * @param hasOlder   true when there are earlier messages to load with {@code before}
 */
public record ChatResponse(String username, boolean canMessage, List<MessageResponse> messages, boolean hasOlder) {
}

package com.springboot.api.expensetracker.social;

import java.time.Instant;

/** One row in the chats list. {@code preview} is the start of the last message. */
public record ConversationSummary(String username, String preview, boolean lastFromMe, Instant lastMessageAt,
                                  long unread, boolean canMessage) {
}

package com.springboot.api.expensetracker.community;

import java.time.Instant;

/** A person you blocked, by username (without the @). {@code id} is the block's id, used to unblock. */
public record BlockedUserResponse(Long id, String username, Instant blockedAt) {
}

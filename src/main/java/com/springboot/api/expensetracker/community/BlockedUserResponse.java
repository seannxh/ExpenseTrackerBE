package com.springboot.api.expensetracker.community;

import java.time.Instant;

/** A person you blocked, by first name only. {@code id} is the block's id, used to unblock. */
public record BlockedUserResponse(Long id, String name, Instant blockedAt) {
}

package com.springboot.api.expensetracker.social;

import java.time.Instant;

/** @param mine true when the caller sent it */
public record MessageResponse(Long id, boolean mine, String body, SharedPostCard sharedPost, Instant createdAt) {
}

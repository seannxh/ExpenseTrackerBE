package com.springboot.api.expensetracker.community;

import java.time.Instant;

/** A reply as the app shows it: the @username only (without the @), like posts. */
public record CommentResponse(Long id, Long postId, Long parentId, String body, DealStatus status, String authorUsername, boolean mine,
                              Instant createdAt) {
}

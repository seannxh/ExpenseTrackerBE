package com.springboot.api.expensetracker.community;

import java.time.Instant;

/** A reply as the app shows it: first name only, like posts. */
public record CommentResponse(Long id, Long postId, Long parentId, String body, DealStatus status, String authorName, boolean mine,
                              Instant createdAt) {
}

package com.springboot.api.expensetracker.community;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * A post as the app shows it. Carries the poster's @username only (without the @), never their name, email or
 * spending.
 *
 * @param mine   true when the caller wrote it (the app shows Edit and Delete)
 * @param myVote the caller's vote: 1, -1 or 0
 * @param hasImage true when {@code GET /api/deals/{id}/image} has a photo
 */
public record DealPostResponse(Long id, String title, String body, String category, String store, String url,
                               BigDecimal price, DealChannel channel, String city, LocalDate expiresOn,
                               String videoUrl, boolean hasImage,
                               DealStatus status, int score, int commentCount, String authorUsername,
                               boolean saved,
                               boolean mine, int myVote, Instant createdAt, Instant updatedAt) {
}

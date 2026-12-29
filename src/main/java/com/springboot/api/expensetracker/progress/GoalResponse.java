package com.springboot.api.expensetracker.progress;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * @param daysToGo at the user's recent saving pace, how many days until they can afford it; null when they aren't
 *                 saving yet (or it's already reached)
 */
public record GoalResponse(Long id, String title, BigDecimal targetAmount, BigDecimal savedAmount, String imageUrl,
                           int percent, Integer daysToGo, Instant achievedAt) {
}

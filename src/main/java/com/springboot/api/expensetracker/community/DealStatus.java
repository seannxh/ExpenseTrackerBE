package com.springboot.api.expensetracker.community;

/**
 * Visibility of a post. Only VISIBLE posts appear in feeds. The moderation agent (a later PR) sets UNDER_REVIEW or
 * REMOVED; nothing is hard-deleted except by its author or an account deletion.
 */
public enum DealStatus {
    VISIBLE,
    UNDER_REVIEW,
    REMOVED
}

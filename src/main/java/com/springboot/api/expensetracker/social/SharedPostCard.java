package com.springboot.api.expensetracker.social;

import java.math.BigDecimal;

/**
 * A deal post or clip (a post with a video link) shared in a chat, shown as a card. When the post was deleted, hidden for review, or is by someone the
 * reader blocked, only {@code id} and {@code available = false} are filled in.
 */
public record SharedPostCard(Long id, boolean available, String title, String store, BigDecimal price,
                             String category, String url, String videoUrl, boolean hasImage, String authorUsername) {

    static SharedPostCard unavailable(Long id) {
        return new SharedPostCard(id, false, null, null, null, null, null, null, false, null);
    }
}

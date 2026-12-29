package com.springboot.api.expensetracker.profile;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Someone's profile page. When {@code visible} is false (you don't follow each other), only the username and the
 * follow status come back. Otherwise each part is present only if its owner shares it; a missing part is hidden.
 * {@code privacy} is only sent to the owner.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ShowcaseResponse(String username, FollowStatus followStatus, boolean visible, String avatarUrl,
                               String backgroundUrl, BigDecimal netWorth, List<AssetResponse> assets,
                               BigDecimal monthSpending, List<PostItem> posts, List<CommentItem> comments,
                               PrivacySettings privacy) {

    public record PostItem(Long id, String title, String store, BigDecimal price, Instant createdAt) {
    }

    public record CommentItem(Long id, Long postId, String postTitle, String body, Instant createdAt) {
    }

    static ShowcaseResponse hidden(String username, FollowStatus status) {
        return new ShowcaseResponse(username, status, false, null, null, null, null, null, null, null, null);
    }
}

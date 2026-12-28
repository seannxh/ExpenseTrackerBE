package com.springboot.api.expensetracker.social;

import java.time.Instant;

/**
 * Someone's profile page: username, how you stand with them, and follow counts. Never a name or email.
 *
 * @param iFollow    true when the caller follows them
 * @param followsMe  true when they follow the caller
 * @param posts      how many live deals they've posted
 */
public record PublicProfileResponse(String username, Relationship relationship, Long requestId, Instant since,
                                    long followers, long following, boolean iFollow, boolean followsMe, long posts) {
}

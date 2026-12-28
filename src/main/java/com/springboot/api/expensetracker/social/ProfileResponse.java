package com.springboot.api.expensetracker.social;

import java.time.Instant;

/**
 * The caller's own profile.
 *
 * @param canChangeUsernameAt null when they can change it now; otherwise the earliest time they can
 * @param usernameChangeDays  how many days apart username changes must be
 * @param followers           people following you, not counting anyone either of you blocked
 * @param following           people you follow, counted the same way
 */
public record ProfileResponse(String username, Instant canChangeUsernameAt, long usernameChangeDays,
                              long followers, long following) {
}

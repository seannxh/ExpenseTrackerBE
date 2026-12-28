package com.springboot.api.expensetracker.social;

import java.time.Instant;

/**
 * Another person as the app shows them: username only, never a name or email.
 *
 * @param requestId the pending request between you, for REQUEST_SENT (cancel) and REQUEST_RECEIVED (accept/decline)
 * @param since     when the request was sent or the friendship began; null otherwise
 */
public record PersonResponse(String username, Relationship relationship, Long requestId, Instant since) {
}

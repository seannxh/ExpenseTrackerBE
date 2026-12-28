package com.springboot.api.expensetracker.security;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One-time codes that carry a finished Google sign-in from the backend's redirect to the frontend.
 *
 * The redirect puts only this short code in the URL. The frontend trades it for cookies with
 * {@code POST /api/auth/oauth/exchange}, so no real token ever appears in an address bar or browser history.
 * A code works once and expires after a minute.
 *
 * Codes are kept in memory, which is fine for one server instance. With several instances behind a load
 * balancer, move them to the database so any instance can redeem them.
 */
@Component
public class OAuthLoginCodes {

    static final Duration LIFETIME = Duration.ofMinutes(1);

    private record Pending(String email, Instant expiresAt) {
    }

    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    private final Clock clock;

    public OAuthLoginCodes() {
        this(Clock.systemUTC());
    }

    OAuthLoginCodes(Clock clock) {
        this.clock = clock;
    }

    /** A new code for the signed-in user's email. */
    public String issue(String email) {
        dropExpired();
        String code = TokenHasher.randomToken();
        pending.put(TokenHasher.sha256(code), new Pending(email, clock.instant().plus(LIFETIME)));
        return code;
    }

    /** The email the code was issued for, or null if the code is unknown, used or expired. Using it ends it. */
    public String redeem(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        Pending found = pending.remove(TokenHasher.sha256(code));
        return found != null && found.expiresAt().isAfter(clock.instant()) ? found.email() : null;
    }

    private void dropExpired() {
        Instant now = clock.instant();
        pending.values().removeIf(p -> !p.expiresAt().isAfter(now));
    }
}

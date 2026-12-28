package com.springboot.api.expensetracker.security;

import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.RefreshToken;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.model.UserSession;
import com.springboot.api.expensetracker.repository.RefreshTokenRepository;
import com.springboot.api.expensetracker.repository.UserSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Our own sign-in sessions, instead of JWTs.
 *
 * <p>Signing in creates two random IDs, like two keys:
 * <ul>
 *   <li>a <b>session ID</b> (2 hours by default) that the browser sends with every API call, and</li>
 *   <li>a <b>refresh ID</b> (30 days by default) that is only used to get a new session ID when the old one runs out.</li>
 * </ul>
 * The database keeps only their SHA-256 hashes. Every refresh swaps the refresh ID for a new one (rotation). If an
 * old, already-swapped refresh ID shows up again, someone copied it, so every session of that user is ended.
 *
 * <p>Unlike a JWT, a session can be ended on the server right away: deleting the row is enough.
 */
@Service
public class SessionService {

    private static final Logger log = LoggerFactory.getLogger(SessionService.class);
    private static final String INVALID_REFRESH = "Invalid or expired refresh token";

    /**
     * Two tabs can run out at the same moment and both send the same refresh ID. The second one, a few seconds
     * after the swap, is not theft, so it only fails; the tab then uses the cookie the first one got.
     */
    static final Duration SAME_BROWSER_GRACE = Duration.ofSeconds(30);

    /** What the browser gets after signing in: two IDs for its cookies and who signed in. */
    public record Tokens(String sessionId, String refreshId, Long userId) {
    }

    private final UserSessionRepository sessions;
    private final RefreshTokenRepository refreshTokens;
    private final Duration sessionTtl;
    private final Duration refreshTtl;

    public SessionService(UserSessionRepository sessions,
                          RefreshTokenRepository refreshTokens,
                          @Value("${app.auth.session-minutes:120}") long sessionMinutes,
                          @Value("${app.auth.refresh-days:30}") long refreshDays) {
        this.sessions = sessions;
        this.refreshTokens = refreshTokens;
        this.sessionTtl = Duration.ofMinutes(sessionMinutes);
        this.refreshTtl = Duration.ofDays(refreshDays);
    }

    public Duration sessionTtl() {
        return sessionTtl;
    }

    public Duration refreshTtl() {
        return refreshTtl;
    }

    /** Signs a user in on one browser. */
    @Transactional
    public Tokens start(UserModel user) {
        Instant now = Instant.now();
        sessions.deleteExpired(now);
        refreshTokens.deleteExpired(now);

        String refreshId = TokenHasher.randomToken();
        RefreshToken refresh = new RefreshToken();
        refresh.setTokenHash(TokenHasher.sha256(refreshId));
        refresh.setUserId(user.getId());
        refresh.setExpiresAt(now.plus(refreshTtl));
        refreshTokens.save(refresh);

        return new Tokens(newSession(user.getId(), refresh.getId(), now), refreshId, user.getId());
    }

    /** The user a session ID belongs to, if it exists and hasn't run out. */
    @Transactional(readOnly = true)
    public Optional<Long> userIdFor(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return Optional.empty();
        }
        return sessions.findByTokenHash(TokenHasher.sha256(sessionId))
                .filter(s -> s.getExpiresAt().isAfter(Instant.now()))
                .map(UserSession::getUserId);
    }

    /** Trades a refresh ID for a new session ID and a new refresh ID. The old refresh ID stops working. */
    @Transactional(noRollbackFor = ApiException.class)
    public Tokens refresh(String refreshId) {
        if (refreshId == null || refreshId.isBlank()) {
            throw ApiException.unauthorized(INVALID_REFRESH);
        }
        RefreshToken stored = refreshTokens.findByTokenHash(TokenHasher.sha256(refreshId))
                .orElseThrow(() -> ApiException.unauthorized(INVALID_REFRESH));

        Instant now = Instant.now();
        if (stored.getRotatedAt() != null && stored.getRotatedAt().plus(SAME_BROWSER_GRACE).isBefore(now)) {
            // This refresh ID was swapped for a new one a while ago, so someone else has a copy of it.
            log.warn("Reused refresh token for user id={}; ending all of their sessions", stored.getUserId());
            endAllFor(stored.getUserId());
            throw ApiException.unauthorized(INVALID_REFRESH);
        }
        if (stored.isRevoked() || !stored.getExpiresAt().isAfter(now)) {
            throw ApiException.unauthorized(INVALID_REFRESH);
        }
        stored.setRevoked(true);
        stored.setRotatedAt(now);
        refreshTokens.save(stored);
        sessions.deleteByRefreshTokenId(stored.getId());

        String newRefreshId = TokenHasher.randomToken();
        RefreshToken next = new RefreshToken();
        next.setTokenHash(TokenHasher.sha256(newRefreshId));
        next.setUserId(stored.getUserId());
        next.setExpiresAt(now.plus(refreshTtl));
        refreshTokens.save(next);

        return new Tokens(newSession(stored.getUserId(), next.getId(), now), newRefreshId, stored.getUserId());
    }

    /** Signs one browser out. Either ID is enough; both are fine. */
    @Transactional
    public void end(String sessionId, String refreshId) {
        if (sessionId != null && !sessionId.isBlank()) {
            sessions.findByTokenHash(TokenHasher.sha256(sessionId)).ifPresent(s -> {
                if (s.getRefreshTokenId() != null) {
                    refreshTokens.findById(s.getRefreshTokenId()).ifPresent(this::revoke);
                }
                sessions.delete(s);
            });
        }
        if (refreshId != null && !refreshId.isBlank()) {
            refreshTokens.findByTokenHash(TokenHasher.sha256(refreshId)).ifPresent(r -> {
                revoke(r);
                sessions.deleteByRefreshTokenId(r.getId());
            });
        }
    }

    /** Signs a user out everywhere: after a password change or reset, or when an account is taken over. */
    @Transactional
    public void endAllFor(Long userId) {
        sessions.deleteAllForUser(userId);
        refreshTokens.revokeAllForUser(userId);
    }

    /** For deleting an account: removes the rows instead of only marking them. */
    @Transactional
    public void deleteAllFor(Long userId) {
        sessions.deleteAllForUser(userId);
        refreshTokens.deleteByUserId(userId);
    }

    private String newSession(Long userId, Long refreshTokenId, Instant now) {
        String sessionId = TokenHasher.randomToken();
        UserSession session = new UserSession();
        session.setTokenHash(TokenHasher.sha256(sessionId));
        session.setUserId(userId);
        session.setRefreshTokenId(refreshTokenId);
        session.setExpiresAt(now.plus(sessionTtl));
        sessions.save(session);
        return sessionId;
    }

    private void revoke(RefreshToken token) {
        token.setRevoked(true);
        refreshTokens.save(token);
    }
}

package com.springboot.api.expensetracker;

import com.springboot.api.expensetracker.security.JwtUtils;
import com.springboot.api.expensetracker.security.InMemoryRateLimiter;
import com.springboot.api.expensetracker.security.TokenHasher;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class UnitTests {

    static final String SECRET = "unit-test-secret-unit-test-secret-unit-test-secret-unit-test-secret-123456";

    @Test
    void rateLimiterBlocksAfterMaxAndRecoversAfterWindow() {
        AtomicLong now = new AtomicLong(1_000);
        InMemoryRateLimiter limiter = new InMemoryRateLimiter(2, Duration.ofSeconds(10), now::get);

        assertTrue(limiter.tryAcquire("ip"));
        assertTrue(limiter.tryAcquire("ip"));
        assertFalse(limiter.tryAcquire("ip"));
        assertTrue(limiter.tryAcquire("other-ip"), "keys are independent");

        now.addAndGet(10_001);
        assertTrue(limiter.tryAcquire("ip"), "window slides");
    }

    @Test
    void jwtTypesAreNotInterchangeable() {
        JwtUtils jwt = new JwtUtils(SECRET);
        String access = jwt.generateToken("a@b.com");
        String refresh = jwt.generateRefreshToken("a@b.com");

        assertEquals("a@b.com", jwt.parseSubject(access, JwtUtils.ACCESS));
        assertEquals("a@b.com", jwt.parseSubject(refresh, JwtUtils.REFRESH));
        assertThrows(Exception.class, () -> jwt.parseSubject(refresh, JwtUtils.ACCESS));
        assertThrows(Exception.class, () -> jwt.parseSubject(access, JwtUtils.REFRESH));
        assertNotEquals(refresh, jwt.generateRefreshToken("a@b.com"), "jti makes every refresh token unique");
    }

    @Test
    void jwtRejectsTamperedAndForeignTokens() {
        JwtUtils jwt = new JwtUtils(SECRET);
        JwtUtils other = new JwtUtils(SECRET.replace("unit", "evil"));
        String token = jwt.generateToken("a@b.com");

        assertThrows(Exception.class, () -> other.parseSubject(token, JwtUtils.ACCESS));
        assertThrows(Exception.class, () -> jwt.parseSubject(token + "x", JwtUtils.ACCESS));
    }

    @Test
    void shortJwtSecretFailsFast() {
        assertThrows(IllegalStateException.class, () -> new JwtUtils("too-short"));
    }

    @Test
    void tokenHelpers() {
        assertEquals("a@b.com", TokenHasher.normalizeEmail("  A@B.Com "));
        assertNull(TokenHasher.normalizeEmail(null));
        assertEquals(64, TokenHasher.sha256("x").length());
        assertNotEquals(TokenHasher.randomToken(), TokenHasher.randomToken());
        assertTrue(TokenHasher.randomToken().length() >= 43);
    }
}

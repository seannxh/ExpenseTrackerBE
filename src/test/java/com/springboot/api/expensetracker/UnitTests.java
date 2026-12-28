package com.springboot.api.expensetracker;

import com.springboot.api.expensetracker.security.InMemoryRateLimiter;
import com.springboot.api.expensetracker.security.TokenHasher;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class UnitTests {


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
    void tokenHelpers() {
        assertEquals("a@b.com", TokenHasher.normalizeEmail("  A@B.Com "));
        assertNull(TokenHasher.normalizeEmail(null));
        assertEquals(64, TokenHasher.sha256("x").length());
        assertNotEquals(TokenHasher.randomToken(), TokenHasher.randomToken());
        assertTrue(TokenHasher.randomToken().length() >= 43);
    }
}

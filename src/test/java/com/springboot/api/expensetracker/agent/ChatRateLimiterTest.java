package com.springboot.api.expensetracker.agent;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class ChatRateLimiterTest {

    /** A clock we can move forward by hand. */
    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-28T00:00:00Z");

        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
        void advance(Duration d) { now = now.plus(d); }
    }

    @Test
    void allowsUpToLimit_thenBlocks() {
        ChatRateLimiter limiter = new ChatRateLimiter(3, new MutableClock());
        assertTrue(limiter.tryAcquire("a@x.com"));
        assertTrue(limiter.tryAcquire("a@x.com"));
        assertTrue(limiter.tryAcquire("a@x.com"));
        assertFalse(limiter.tryAcquire("a@x.com"));
    }

    @Test
    void usersHaveSeparateLimits() {
        ChatRateLimiter limiter = new ChatRateLimiter(1, new MutableClock());
        assertTrue(limiter.tryAcquire("a@x.com"));
        assertTrue(limiter.tryAcquire("b@x.com"));
        assertFalse(limiter.tryAcquire("a@x.com"));
    }

    @Test
    void windowSlides_afterOneMinute() {
        MutableClock clock = new MutableClock();
        ChatRateLimiter limiter = new ChatRateLimiter(1, clock);
        assertTrue(limiter.tryAcquire("a@x.com"));
        assertFalse(limiter.tryAcquire("a@x.com"));

        clock.advance(Duration.ofSeconds(61));
        assertTrue(limiter.tryAcquire("a@x.com"));
    }
}

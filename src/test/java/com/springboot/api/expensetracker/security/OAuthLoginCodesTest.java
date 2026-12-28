package com.springboot.api.expensetracker.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class OAuthLoginCodesTest {

    private static class MovableClock extends Clock {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void aCodeExpiresAfterAMinute() {
        MovableClock clock = new MovableClock();
        OAuthLoginCodes codes = new OAuthLoginCodes(clock);
        String code = codes.issue("a@b.com");
        clock.now = clock.now.plus(OAuthLoginCodes.LIFETIME).plusSeconds(1);
        assertNull(codes.redeem(code));
    }

    @Test
    void aCodeWorksOnlyOnce() {
        OAuthLoginCodes codes = new OAuthLoginCodes();
        String code = codes.issue("a@b.com");
        assertEquals("a@b.com", codes.redeem(code));
        assertNull(codes.redeem(code));
        assertNull(codes.redeem(null));
    }
}

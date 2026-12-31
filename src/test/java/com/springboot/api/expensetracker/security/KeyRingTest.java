package com.springboot.api.expensetracker.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class KeyRingTest {

    private static final String A = "first-key-first-key-first-key-123";
    private static final String B = "second-key-second-key-second-key-";
    private static final String C = "third,key,with,commas,third,key,with,commas";
    private static final byte[] HERE = {1};

    private static KeyRing ring(String current, String old) {
        return new KeyRing("TEST_KEY", current, old);
    }

    @Test
    void oldKeysReadButOnlyTheCurrentOneWrites() {
        String before = ring(A, "").seal("hello", HERE);
        KeyRing swapped = ring(B, A);
        assertEquals(new KeyRing.Opened("hello", false), swapped.open(before, HERE));
        String after = swapped.seal("hello", HERE);
        assertEquals(new KeyRing.Opened("hello", true), swapped.open(after, HERE));
        assertThrows(IllegalStateException.class, () -> ring(A, "").open(after, HERE), "never sealed with the old key");
        assertThrows(IllegalStateException.class, () -> ring(B, "").open(before, HERE), "the old key is gone");
    }

    @Test
    void severalOldKeysAndOneWithCommasInIt() {
        String a = ring(A, "").seal("a", HERE);
        String c = ring(C, "").seal("c", HERE);
        assertEquals("a", ring(B, C + ", " + A).open(a, HERE).text());
        assertEquals("c", ring(B, C).open(c, HERE).text());
    }

    @Test
    void anOldKeyDoesNotLoosenTheOtherChecks() {
        String sealed = ring(A, "").seal("private", HERE);
        assertThrows(IllegalStateException.class, () -> ring(B, A).open(sealed, new byte[]{2}));
        assertThrows(IllegalStateException.class, () -> ring(B, A).open("not base64!", HERE));
        assertThrows(IllegalStateException.class, () -> ring(B, A).open("AAAA", HERE));
    }

    @Test
    void withoutACurrentKeyItIsOffEvenWithAnOldOne() {
        assertFalse(ring("", A).isConfigured());
        assertThrows(IllegalStateException.class, () -> ring("short", A).seal("x", HERE));
        assertTrue(ring(A, "short").isConfigured(), "a bad old key is ignored");
    }
}

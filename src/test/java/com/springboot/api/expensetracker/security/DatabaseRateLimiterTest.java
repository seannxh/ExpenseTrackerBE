package com.springboot.api.expensetracker.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** Two limiter objects on one database stand in for two servers. */
@SpringBootTest(properties =
        "spring.datasource.url=jdbc:h2:mem:dbratelimit;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@ActiveProfiles("test")
class DatabaseRateLimiterTest {

    private static final Duration MINUTE = Duration.ofMinutes(1);

    @Autowired JdbcTemplate jdbc;

    // Starts exactly on a minute so the tests can say how far into the window they are.
    private final AtomicLong now = new AtomicLong(60_000L * 1_000_000);

    @BeforeEach
    void emptyTable() {
        jdbc.update("DELETE FROM rate_limit_counters");
    }

    private DatabaseRateLimiter server(int max) {
        return new DatabaseRateLimiter(jdbc, max, MINUTE, now::get);
    }

    @Test
    void blocksAfterTheLimitAndKeysAreSeparate() {
        DatabaseRateLimiter limiter = server(2);
        assertTrue(limiter.tryAcquire("/api/auth/login|ip:1.1.1.1"));
        assertTrue(limiter.tryAcquire("/api/auth/login|ip:1.1.1.1"));
        assertFalse(limiter.tryAcquire("/api/auth/login|ip:1.1.1.1"));
        assertTrue(limiter.tryAcquire("/api/auth/login|ip:2.2.2.2"), "another caller has its own allowance");
        assertEquals(60, limiter.retryAfterSeconds());
    }

    @Test
    void twoServersShareOneAllowance() {
        DatabaseRateLimiter a = server(3);
        DatabaseRateLimiter b = server(3);
        assertTrue(a.tryAcquire("k"));
        assertTrue(b.tryAcquire("k"));
        assertTrue(a.tryAcquire("k"));
        assertFalse(b.tryAcquire("k"), "the in-memory limiter would have allowed 3 more here");
    }

    @Test
    void lastMinuteStillCountsInProportion() {
        DatabaseRateLimiter limiter = server(4);
        for (int i = 0; i < 4; i++) assertTrue(limiter.tryAcquire("k"));

        now.addAndGet(60_000 + 30_000); // halfway into the next minute: half of last minute's 4 still count
        assertTrue(limiter.tryAcquire("k"));
        assertTrue(limiter.tryAcquire("k"));
        assertFalse(limiter.tryAcquire("k"));

        now.addAndGet(30_000 + 60_000); // two minutes on, everything has aged out
        for (int i = 0; i < 4; i++) assertTrue(limiter.tryAcquire("k"));
    }

    @Test
    void oldRowsAreCleanedUp() {
        DatabaseRateLimiter limiter = server(5);
        limiter.tryAcquire("a");
        now.addAndGet(5 * 60_000);
        limiter.tryAcquire("b");
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM rate_limit_counters", Integer.class));
    }

    @Test
    void neverStoresTheCallerInPlainText() {
        server(5).tryAcquire("/api/auth/login|ip:203.0.113.7");
        String stored = jdbc.queryForObject("SELECT bucket_key FROM rate_limit_counters", String.class);
        assertFalse(stored.contains("203.0.113.7"));
        assertEquals(64, stored.length());
    }

    @Test
    void concurrentRequestsOnTwoServersNeverGoOverTheLimit() throws Exception {
        DatabaseRateLimiter a = server(10);
        DatabaseRateLimiter b = server(10);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            DatabaseRateLimiter server = i % 2 == 0 ? a : b;
            Callable<Boolean> call = () -> {
                start.await();
                return server.tryAcquire("busy");
            };
            results.add(pool.submit(call));
        }
        start.countDown();
        int allowed = 0;
        for (Future<Boolean> r : results) if (r.get()) allowed++;
        pool.shutdown();
        assertEquals(10, allowed);
    }
}

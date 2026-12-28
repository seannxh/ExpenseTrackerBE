package com.springboot.api.expensetracker.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * Rate limiter whose counts live in the database (table {@code rate_limit_counters}), so every server sees the same
 * numbers. It needs no extra service such as Redis.
 *
 * <p>Counting uses a sliding window estimate: the current minute's count plus the share of last minute's count that
 * still overlaps the last 60 seconds. Thirty seconds into a minute, half of last minute's requests still count. The
 * increment is one conditional UPDATE, so two servers can't both let the last allowed request through.
 *
 * <p>If the database can't be reached the request is let through and a warning is logged: the rest of the request
 * needs the database anyway, and locking everyone out over a counter would be worse.
 */
public class DatabaseRateLimiter implements RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(DatabaseRateLimiter.class);

    private final JdbcTemplate jdbc;
    private final int maxRequests;
    private final long windowMillis;
    private final LongSupplier clock;
    private volatile long lastCleanup;

    public DatabaseRateLimiter(JdbcTemplate jdbc, int maxRequests, Duration window) {
        this(jdbc, maxRequests, window, System::currentTimeMillis);
    }

    public DatabaseRateLimiter(JdbcTemplate jdbc, int maxRequests, Duration window, LongSupplier clock) {
        this.jdbc = jdbc;
        this.maxRequests = maxRequests;
        this.windowMillis = window.toMillis();
        this.clock = clock;
        this.lastCleanup = clock.getAsLong();
    }

    @Override
    public boolean tryAcquire(String key) {
        long now = clock.getAsLong();
        long windowStart = now - now % windowMillis;
        String bucket = TokenHasher.sha256(key);
        try {
            cleanUpOldWindows(now);
            int allowedThisWindow = maxRequests - stillCountingFromLastWindow(bucket, windowStart, now);
            if (allowedThisWindow <= 0) {
                return false;
            }
            return addHit(bucket, windowStart, allowedThisWindow);
        } catch (DataAccessException e) {
            log.warn("Rate limit check skipped because the database call failed: {}", e.getMessage());
            return true;
        }
    }

    @Override
    public long retryAfterSeconds() {
        return Math.max(1, windowMillis / 1000);
    }

    /** Last window's hits, scaled by how much of it still falls inside the last {@code windowMillis}. Rounded up. */
    private int stillCountingFromLastWindow(String bucket, long windowStart, long now) {
        List<Integer> previous = jdbc.queryForList(
                "SELECT hits FROM rate_limit_counters WHERE bucket_key = ? AND window_start = ?",
                Integer.class, bucket, windowStart - windowMillis);
        if (previous.isEmpty()) {
            return 0;
        }
        double overlap = 1.0 - (double) (now - windowStart) / windowMillis;
        return (int) Math.ceil(previous.get(0) * overlap);
    }

    /** Counts one hit if the window still has room. The WHERE clause makes check and increment one atomic step. */
    private boolean addHit(String bucket, long windowStart, int allowedThisWindow) {
        String increment = "UPDATE rate_limit_counters SET hits = hits + 1 "
                + "WHERE bucket_key = ? AND window_start = ? AND hits < ?";
        if (jdbc.update(increment, bucket, windowStart, allowedThisWindow) == 1) {
            return true;
        }
        try {
            jdbc.update("INSERT INTO rate_limit_counters (bucket_key, window_start, hits) VALUES (?, ?, 1)",
                    bucket, windowStart);
            return true;
        } catch (DuplicateKeyException rowAlreadyThere) {
            // Either the window is full, or another server inserted the row a moment ago. Try the increment once more.
            return jdbc.update(increment, bucket, windowStart, allowedThisWindow) == 1;
        }
    }

    /** At most once a window, delete rows too old to matter, so the table stays small. */
    private void cleanUpOldWindows(long now) {
        if (now - lastCleanup < windowMillis) {
            return;
        }
        lastCleanup = now;
        jdbc.update("DELETE FROM rate_limit_counters WHERE window_start < ?", now - 2 * windowMillis);
    }
}

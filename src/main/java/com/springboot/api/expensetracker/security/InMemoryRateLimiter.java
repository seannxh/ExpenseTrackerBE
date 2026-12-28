package com.springboot.api.expensetracker.security;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Sliding-window limiter kept in this server's memory. Each server counts on its own, so with two servers a caller gets
 * twice the allowance. Use {@link DatabaseRateLimiter} when more than one server runs.
 */
public class InMemoryRateLimiter implements RateLimiter {

    private final int maxRequests;
    private final long windowMillis;
    private final LongSupplier clock;
    private final ConcurrentHashMap<String, Deque<Long>> hits = new ConcurrentHashMap<>();
    private volatile long lastSweep;

    public InMemoryRateLimiter(int maxRequests, Duration window) {
        this(maxRequests, window, System::currentTimeMillis);
    }

    public InMemoryRateLimiter(int maxRequests, Duration window, LongSupplier clock) {
        this.maxRequests = maxRequests;
        this.windowMillis = window.toMillis();
        this.clock = clock;
        this.lastSweep = clock.getAsLong();
    }

    @Override
    public boolean tryAcquire(String key) {
        long now = clock.getAsLong();
        sweep(now);
        Deque<Long> deque = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            while (!deque.isEmpty() && now - deque.peekFirst() >= windowMillis) {
                deque.pollFirst();
            }
            if (deque.size() >= maxRequests) {
                return false;
            }
            deque.addLast(now);
            return true;
        }
    }

    @Override
    public long retryAfterSeconds() {
        return Math.max(1, windowMillis / 1000);
    }

    // Drops idle keys so the map cannot grow without bound.
    private void sweep(long now) {
        if (now - lastSweep < windowMillis) {
            return;
        }
        lastSweep = now;
        hits.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                Long last = e.getValue().peekLast();
                return last == null || now - last >= windowMillis;
            }
        });
    }
}

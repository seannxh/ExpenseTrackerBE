package com.springboot.api.expensetracker.security;

/** Decides whether a caller may make one more request right now. */
public interface RateLimiter {

    /** Records an attempt for the key; returns false if the key is over its limit. */
    boolean tryAcquire(String key);

    /** Seconds to tell a refused caller to wait (the Retry-After header). */
    long retryAfterSeconds();
}

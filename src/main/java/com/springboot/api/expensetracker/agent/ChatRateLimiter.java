package com.springboot.api.expensetracker.agent;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Simple per-user sliding-window limiter for the AI chat endpoint.
 *
 * Every chat message can trigger several paid OpenAI calls, so one user (or a stolen token)
 * spamming the endpoint could run up the bill. This caps how many chat requests each user
 * can make per minute.
 *
 * Trade-off: state lives in memory, so it's per server instance and resets on deploy.
 * That's fine for a single Elastic Beanstalk instance; with several instances you'd move
 * this to Redis so all servers share one count.
 */
@Component
public class ChatRateLimiter {

    private static final long WINDOW_MILLIS = 60_000;

    private final int maxPerMinute;
    private final Clock clock;
    private final Map<String, Deque<Long>> requestsByUser = new ConcurrentHashMap<>();

    @Autowired
    public ChatRateLimiter(@Value("${chat.rate-limit.per-minute:20}") int maxPerMinute) {
        this(maxPerMinute, Clock.systemUTC());
    }

    ChatRateLimiter(int maxPerMinute, Clock clock) {
        this.maxPerMinute = maxPerMinute;
        this.clock = clock;
    }

    /** Records the request and returns true if the user is still under the limit. */
    public boolean tryAcquire(String userKey) {
        long now = clock.millis();
        Deque<Long> times = requestsByUser.computeIfAbsent(userKey, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && now - times.peekFirst() >= WINDOW_MILLIS) {
                times.pollFirst();
            }
            if (times.size() >= maxPerMinute) {
                return false;
            }
            times.addLast(now);
            return true;
        }
    }
}

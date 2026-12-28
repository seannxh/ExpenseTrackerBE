package com.springboot.api.expensetracker.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import jakarta.persistence.*;
import java.io.Serializable;
import java.util.Objects;

/**
 * How many requests one caller made to one limited path in one time window. Shared by every server through the
 * database, so the limit holds however many servers run. Only a hash of the caller is stored, never an IP or email.
 * The entity exists so the table is created with the rest of the schema; {@code DatabaseRateLimiter} reads and
 * writes it with plain SQL so the increment is atomic.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "rate_limit_counters", indexes = @Index(name = "idx_rate_limit_window", columnList = "windowStart"))
@IdClass(RateLimitCounter.Key.class)
public class RateLimitCounter {

    /** SHA-256 of path and caller. */
    @Id
    @Column(length = 64)
    private String bucketKey;

    /** Start of the window, in epoch milliseconds. */
    @Id
    private Long windowStart;

    @Column(nullable = false)
    private int hits;

    @Getter
    @Setter
    @NoArgsConstructor
    public static class Key implements Serializable {
        private String bucketKey;
        private Long windowStart;

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(bucketKey, k.bucketKey) && Objects.equals(windowStart, k.windowStart);
        }

        @Override
        public int hashCode() {
            return Objects.hash(bucketKey, windowStart);
        }
    }
}

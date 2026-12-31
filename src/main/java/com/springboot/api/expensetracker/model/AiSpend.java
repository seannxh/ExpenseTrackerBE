package com.springboot.api.expensetracker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;

/**
 * What the AI cost one person, or the whole app, on one day. Like {@link RateLimitCounter}, the entity exists so the
 * table is part of the schema; {@code AiBudget} reads and writes it with plain SQL so checking and adding is one step.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "ai_spend")
@IdClass(AiSpend.Key.class)
public class AiSpend {

    /** SHA-256 of the person's email, or "total" for the whole app. */
    @Id
    @Column(length = 64)
    private String spender;

    /** The day in UTC. */
    @Id
    private LocalDate spendDay;

    /** Billionths of a dollar, so a single token is still a whole number. */
    @Column(nullable = false)
    private long spentNanos;

    @Column(nullable = false)
    private long tokensIn;

    @Column(nullable = false)
    private long tokensOut;

    @Getter
    @Setter
    @NoArgsConstructor
    public static class Key implements Serializable {
        private String spender;
        private LocalDate spendDay;

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(spender, k.spender) && Objects.equals(spendDay, k.spendDay);
        }

        @Override
        public int hashCode() {
            return Objects.hash(spender, spendDay);
        }
    }
}

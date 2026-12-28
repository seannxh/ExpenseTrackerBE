package com.springboot.api.expensetracker.alerts;

import lombok.Getter;
import lombok.NoArgsConstructor;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

/** One reminder already sent, so the same renewal is never emailed twice. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(name = "uk_sub_alert", columnNames = {"userId", "subscriptionKey", "chargeDate"}))
@Getter
@NoArgsConstructor
public class SubscriptionAlert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long userId;

    @Column(length = 255)
    private String subscriptionKey;

    private LocalDate chargeDate;

    private Instant sentAt;

    public SubscriptionAlert(Long userId, String subscriptionKey, LocalDate chargeDate) {
        this.userId = userId;
        this.subscriptionKey = subscriptionKey;
        this.chargeDate = chargeDate;
        this.sentAt = Instant.now();
    }
}

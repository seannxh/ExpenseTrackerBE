package com.springboot.api.expensetracker.profile;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** One person's net worth on one day, for the chart over time. Only the owner ever sees it. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "net_worth_snapshots",
        uniqueConstraints = @UniqueConstraint(name = "uk_net_worth_snapshots_user_day", columnNames = {"userId", "takenOn"}))
public class NetWorthSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false)
    private LocalDate takenOn;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal owned;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal owed;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal net;

    @Column(nullable = false)
    private Instant updatedAt;
}

package com.springboot.api.expensetracker.progress;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/** Something the user is saving up for, with a picture to keep them going. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "goals", indexes = @Index(name = "ix_goals_user", columnList = "userId"))
public class Goal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false, length = GoalRequest.MAX_TITLE)
    private String title;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal targetAmount;

    /** Already put aside for it. */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal savedAmount;

    /** An https link, or "preset:" and the name of one of the app's own pictures. */
    @Column(length = 255)
    private String imageUrl;

    /** When saved reached the target. Null until then. */
    private Instant achievedAt;

    @Column(nullable = false)
    private Instant createdAt;
}

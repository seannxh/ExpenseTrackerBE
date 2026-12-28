package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.model.UserModel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * The one-to-one chat between two people, stored once per pair with the lower user id first. Deleting either account
 * deletes it, and with it every message in it.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "conversations",
        uniqueConstraints = @UniqueConstraint(name = "uk_conversations_pair", columnNames = {"low_user_id", "high_user_id"}),
        indexes = @Index(name = "ix_conversations_high", columnList = "high_user_id"))
public class Conversation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "low_user_id", nullable = false, columnDefinition = "BIGINT")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private UserModel lowUser;

    @Column(name = "low_user_id", insertable = false, updatable = false)
    private Long lowUserId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "high_user_id", nullable = false, columnDefinition = "BIGINT")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private UserModel highUser;

    @Column(name = "high_user_id", insertable = false, updatable = false)
    private Long highUserId;

    /** Id of the newest message each side has seen; 0 means none. Changed only by update queries. */
    @Column(nullable = false)
    private long lowReadUpTo;

    @Column(nullable = false)
    private long highReadUpTo;

    private Instant lastMessageAt;

    @Column(nullable = false)
    private Instant createdAt;

    public Long otherThan(Long userId) {
        return lowUserId.equals(userId) ? highUserId : lowUserId;
    }

    public long readUpToFor(Long userId) {
        return lowUserId.equals(userId) ? lowReadUpTo : highReadUpTo;
    }
}

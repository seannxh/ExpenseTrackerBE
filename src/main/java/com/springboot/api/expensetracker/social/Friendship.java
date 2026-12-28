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
 * Two people who are friends. Stored once per pair, lower user id first, so the unique key stops duplicates.
 * Deleting either account deletes it.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "friendships",
        uniqueConstraints = @UniqueConstraint(name = "uk_friendships_pair", columnNames = {"low_user_id", "high_user_id"}),
        indexes = @Index(name = "ix_friendships_high", columnList = "high_user_id"))
public class Friendship {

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

    @Column(nullable = false)
    private Instant createdAt;

    public Long otherThan(Long userId) {
        return lowUserId.equals(userId) ? highUserId : lowUserId;
    }
}

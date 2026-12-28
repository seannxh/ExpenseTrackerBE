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
 * One person following another, like on X or Instagram: no request or approval, and it only goes one way.
 * Following someone puts their deals in your Following feed. Deleting either account deletes it.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "follows",
        uniqueConstraints = @UniqueConstraint(name = "uk_follows_pair", columnNames = {"follower_id", "followed_id"}),
        indexes = @Index(name = "ix_follows_followed", columnList = "followed_id"))
public class Follow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "follower_id", nullable = false, columnDefinition = "BIGINT")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private UserModel follower;

    @Column(name = "follower_id", insertable = false, updatable = false)
    private Long followerId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "followed_id", nullable = false, columnDefinition = "BIGINT")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private UserModel followed;

    @Column(name = "followed_id", insertable = false, updatable = false)
    private Long followedId;

    @Column(nullable = false)
    private Instant createdAt;
}

package com.springboot.api.expensetracker.community;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import jakarta.persistence.*;
import java.time.Instant;

/** The blocker no longer sees the blocked person's posts. The blocked person isn't told. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "user_blocks",
        uniqueConstraints = @UniqueConstraint(name = "uk_user_block_pair", columnNames = {"blockerId", "blockedId"}),
        indexes = @Index(name = "ix_user_blocks_blocked", columnList = "blockedId"))
public class UserBlock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long blockerId;

    @Column(nullable = false)
    private Long blockedId;

    @Column(nullable = false)
    private Instant createdAt;
}

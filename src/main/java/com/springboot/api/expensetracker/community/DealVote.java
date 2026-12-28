package com.springboot.api.expensetracker.community;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import jakarta.persistence.*;

/** One person's vote on one post: +1 or -1. Clearing a vote deletes the row. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "deal_votes",
        uniqueConstraints = @UniqueConstraint(name = "uk_deal_vote_post_user", columnNames = {"postId", "userId"}),
        indexes = @Index(name = "ix_deal_votes_user", columnList = "userId"))
public class DealVote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long postId;

    @Column(nullable = false)
    private Long userId;

    /** "value" is a reserved word in H2 and some MySQL modes, so the column has its own name. */
    @Column(name = "vote_value", nullable = false)
    private int value;
}

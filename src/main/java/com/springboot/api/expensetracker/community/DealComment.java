package com.springboot.api.expensetracker.community;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.*;
import java.time.Instant;

/** A reply under a deal. Replies are one level deep, like a thread on X. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "deal_comments", indexes = {
        @Index(name = "ix_deal_comments_post", columnList = "postId,createdAt"),
        @Index(name = "ix_deal_comments_author", columnList = "authorId,createdAt")})
public class DealComment {

    public static final int MAX_BODY = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long postId;

    @Column(nullable = false)
    private Long authorId;

    /** The reply this one answers, or null for a top-level reply. Threads go one level deep. */
    private Long parentId;

    @Column(nullable = false, length = MAX_BODY)
    private String body;

    @Enumerated(EnumType.STRING)

    @JdbcTypeCode(SqlTypes.VARCHAR) // a plain varchar, as before Hibernate 6, not a MySQL ENUM
    @Column(nullable = false, length = 20)
    private DealStatus status = DealStatus.VISIBLE;

    @Column(nullable = false)
    private Instant createdAt;
}

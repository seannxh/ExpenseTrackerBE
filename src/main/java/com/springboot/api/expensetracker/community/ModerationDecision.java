package com.springboot.api.expensetracker.community;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.*;
import java.time.Instant;

/** Every hold, removal and restore, by the agent or a reviewer, so a takedown can always be explained and undone. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "moderation_decisions", indexes = @Index(name = "ix_moderation_target", columnList = "targetType,targetId,createdAt"))
public class ModerationDecision {

    public enum TargetType { POST, COMMENT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)

    @JdbcTypeCode(SqlTypes.VARCHAR) // a plain varchar, as before Hibernate 6, not a MySQL ENUM
    @Column(nullable = false, length = 10)
    private TargetType targetType;

    @Column(nullable = false)
    private Long targetId;

    @Enumerated(EnumType.STRING)

    @JdbcTypeCode(SqlTypes.VARCHAR) // a plain varchar, as before Hibernate 6, not a MySQL ENUM
    @Column(nullable = false, length = 10)
    private ModerationVerdict verdict;

    @Column(length = 40)
    private String rule;

    @Column(length = 300)
    private String reason;

    /** Null when the agent decided; otherwise the reviewer's user id. */
    private Long reviewerId;

    @Column(nullable = false)
    private Instant createdAt;
}

package com.springboot.api.expensetracker.community;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.*;
import java.time.Instant;

/** One person's report on one reply. Works like {@link DealReport} for posts. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "deal_comment_reports",
        uniqueConstraints = @UniqueConstraint(name = "uk_deal_comment_report", columnNames = {"commentId", "reporterId"}),
        indexes = @Index(name = "ix_deal_comment_reports_reporter", columnList = "reporterId"))
public class DealCommentReport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long commentId;

    @Column(nullable = false)
    private Long reporterId;

    @Enumerated(EnumType.STRING)

    @JdbcTypeCode(SqlTypes.VARCHAR) // a plain varchar, as before Hibernate 6, not a MySQL ENUM
    @Column(nullable = false, length = 30)
    private ReportReason reason;

    @Column(length = ReportRequest.MAX_NOTE)
    private String note;

    @Column(nullable = false)
    private Instant createdAt;
}

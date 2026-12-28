package com.springboot.api.expensetracker.community;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.*;
import java.time.Instant;

/** One person's report on one post. Enough reports from different people hide the post until someone reviews it. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "deal_reports",
        uniqueConstraints = @UniqueConstraint(name = "uk_deal_report_post_reporter", columnNames = {"postId", "reporterId"}),
        indexes = @Index(name = "ix_deal_reports_reporter", columnList = "reporterId"))
public class DealReport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long postId;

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

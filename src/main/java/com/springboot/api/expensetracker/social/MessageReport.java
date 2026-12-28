package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.community.ReportReason;
import com.springboot.api.expensetracker.model.UserModel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.*;
import java.time.Instant;

/** Someone flagged a message they received, for a reviewer to look at. One report per person per message. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "message_reports",
        uniqueConstraints = @UniqueConstraint(name = "uk_message_reports_pair", columnNames = {"message_id", "reporter_id"}))
public class MessageReport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "message_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private DirectMessage message;

    @Column(name = "message_id", insertable = false, updatable = false)
    private Long messageId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reporter_id", nullable = false, columnDefinition = "BIGINT")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private UserModel reporter;

    @Column(name = "reporter_id", insertable = false, updatable = false)
    private Long reporterId;

    @Enumerated(EnumType.STRING)

    @JdbcTypeCode(SqlTypes.VARCHAR) // a plain varchar, as before Hibernate 6, not a MySQL ENUM
    @Column(nullable = false, length = 30)
    private ReportReason reason;

    @Column(length = 500)
    private String note;

    @Column(nullable = false)
    private Instant createdAt;
}

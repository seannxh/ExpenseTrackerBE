package com.springboot.api.expensetracker.model;

import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.Parameter;
import org.hibernate.id.enhanced.SequenceStyleGenerator;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(name = "uk_expense_user_bank_tx", columnNames = {"user_id", "bankTransactionId"}))
@Getter
@Setter
public class ExpenseModel {
    @Id
    // Reserves 50 ids per round trip. pooled-lo is safe on the existing hibernate_sequence table, whatever its value.
    @GeneratedValue(generator = "expense_ids")
    @GenericGenerator(name = "expense_ids", type = SequenceStyleGenerator.class, parameters = {
            @Parameter(name = "sequence_name", value = "hibernate_sequence"),
            @Parameter(name = "increment_size", value = "50"),
            @Parameter(name = "optimizer", value = "pooled-lo")})
    private Long id;

    private String title;
    /** Cents exactly: DECIMAL(12,2), never a floating-point double. */
    @Column(precision = 12, scale = 2)
    private BigDecimal amount;

    private LocalDate date;

    @ManyToOne
    @JoinColumn(name = "user_id", columnDefinition = "BIGINT")
    private UserModel user;

    private String category;

    /** Expense, refund or income. The column default fills in rows saved before refunds existed. */
    @Enumerated(EnumType.STRING)
    @Column(length = 20, nullable = false, columnDefinition = "varchar(20) default 'EXPENSE'")
    private EntryKind kind = EntryKind.EXPENSE;

    /** The settled bank transaction this expense stands for, if any. Keeps a purchase from being added twice. */
    @Column(length = 100)
    private String bankTransactionId;

    /** Set only when the bank created this expense; null when the user recorded it and it was matched later. */
    private Long bankConnectionId;

    public EntryKind getKind() {
        return EntryKind.orDefault(kind);
    }

    public boolean isRefund() {
        return getKind() == EntryKind.REFUND;
    }

    @Override
    public String toString() {
        return "ExpenseModel{id=" + id + ", kind=" + getKind() + ", title='" + title + "', amount=" + amount
                + ", date=" + date + "}";
    }
}

package com.springboot.api.expensetracker.model;

import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.Parameter;

import javax.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Money received. Kept apart from expenses so it can never change a spending total. */
@Getter
@Setter
@Entity
@Table(name = "deposits", uniqueConstraints = @UniqueConstraint(name = "uk_deposit_user_bank_tx", columnNames = {"userId", "bankTransactionId"}))
public class Deposit {

    @Id
    @GeneratedValue(generator = "deposit_ids")
    @GenericGenerator(name = "deposit_ids", strategy = "enhanced-sequence", parameters = {
            @Parameter(name = "sequence_name", value = "deposit_sequence"),
            @Parameter(name = "increment_size", value = "50"),
            @Parameter(name = "optimizer", value = "pooled-lo")})
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 30)
    private String kind;

    @Column(nullable = false)
    private LocalDate date;

    /** Null when the user typed it in. */
    @Column(length = 100)
    private String bankTransactionId;
}

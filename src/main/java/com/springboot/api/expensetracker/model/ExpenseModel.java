package com.springboot.api.expensetracker.model;

import lombok.Getter;
import lombok.Setter;

import javax.persistence.*;
import java.time.LocalDate;

@Entity
@Getter
@Setter
public class ExpenseModel {
    @Id
    @GeneratedValue
    private Long id;

    private String title;
    private Double amount;

    private LocalDate date;

    @ManyToOne
    @JoinColumn(name = "user_id", columnDefinition = "BIGINT")
    private UserModel user;

    private String category;

    /** The settled bank transaction this expense stands for, if any. Keeps a purchase from being added twice. */
    @Column(unique = true, length = 100)
    private String bankTransactionId;

    /** Set only when the bank created this expense; null when the user recorded it and it was matched later. */
    private Long bankConnectionId;

    @Override
    public String toString() {
        return "ExpenseModel{id=" + id + ", title='" + title + "', amount=" + amount + ", date=" + date + "}";
    }
}

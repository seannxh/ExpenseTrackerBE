package com.springboot.api.expensetracker.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import jakarta.persistence.*;
import java.math.BigDecimal;

/** A monthly spending limit for one category. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "budgets", uniqueConstraints = @UniqueConstraint(columnNames = {"userId", "category"}))
public class Budget {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false, length = 100)
    private String category;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;
}

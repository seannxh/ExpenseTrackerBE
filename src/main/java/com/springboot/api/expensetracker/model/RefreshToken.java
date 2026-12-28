package com.springboot.api.expensetracker.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import jakarta.persistence.*;
import java.time.Instant;

/** Server-side record of an issued refresh ID (only its SHA-256 hash is stored). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "refresh_tokens", indexes = @Index(columnList = "userId"))
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false)
    private Instant expiresAt;

    private boolean revoked;

    /** When this token was swapped for a new one; null if it never was. Seeing it again means someone copied it. */
    private Instant rotatedAt;

    private Instant createdAt = Instant.now();
}

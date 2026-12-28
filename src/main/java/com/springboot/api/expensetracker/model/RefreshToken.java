package com.springboot.api.expensetracker.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import javax.persistence.*;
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

    /**
     * True once this token was swapped for a new one. Seeing it again means someone copied it.
     * Boxed so rows created before this column existed (NULL) still load.
     */
    private Boolean rotated;

    public boolean wasRotated() {
        return Boolean.TRUE.equals(rotated);
    }

    private Instant createdAt = Instant.now();
}

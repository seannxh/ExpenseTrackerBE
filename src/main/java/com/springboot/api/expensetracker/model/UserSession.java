package com.springboot.api.expensetracker.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * One signed-in browser. The session ID itself lives only in the user's cookie; this row keeps its SHA-256 hash,
 * so a leaked database can't be used to sign in. It is short-lived and replaced through its refresh token.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "user_sessions", indexes = {@Index(columnList = "userId"), @Index(columnList = "refreshTokenId")})
public class UserSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(nullable = false)
    private Long userId;

    /** The refresh token issued together with this session, so signing out ends both. */
    private Long refreshTokenId;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant createdAt = Instant.now();
}

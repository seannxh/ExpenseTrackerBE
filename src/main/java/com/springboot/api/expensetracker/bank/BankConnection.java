package com.springboot.api.expensetracker.bank;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import jakarta.persistence.*;
import java.time.Instant;

/** One bank login a user connected through Plaid. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "bank_connections", indexes = @Index(columnList = "userId"))
public class BankConnection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false, length = 100)
    private String institutionId;

    @Column(nullable = false, length = 200)
    private String institutionName;

    /** Encrypted by {@link TokenCipher}; it can read the user's transactions, so it is never logged or returned. */
    @Column(nullable = false, length = 500)
    private String encryptedAccessToken;

    /** How far this connection has been read. Null until the first successful sync. */
    @Column(length = 500)
    private String syncCursor;

    /** INVESTMENTS for a retirement or brokerage login, read only for balances. Null (older rows) means a bank. */
    @Column(length = 20)
    private String purpose;

    public boolean isInvestments() {
        return "INVESTMENTS".equals(purpose);
    }

    /** The bank wants the user to sign in again before it shares anything more. */
    @Column(nullable = false)
    private boolean needsLogin;

    private Instant lastSyncedAt;

    /** When the balances of this login's accounts were last read. */
    private Instant balancesAt;
}

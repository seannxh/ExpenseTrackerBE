package com.springboot.api.expensetracker.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import javax.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@Entity
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "user_details")
public class UserModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", columnDefinition = "BIGINT")
    private Long id;
    private String name;

    // Stored lowercase; the unique constraint is the last line of defence against duplicate sign-ups.
    @Column(unique = true)
    private String email;
    @Setter
    @JsonIgnore
    private boolean isOauthUser = false;
    @JsonIgnore
    private String password;

    private String avatarUrl;

    private Instant createdAt;

    // Null means "not set"; existing rows load with null.
    @Column(precision = 12, scale = 2)
    private BigDecimal monthlyTakeHome;

    // Boxed so rows created before these columns existed (NULL) still load.
    @JsonIgnore
    private Integer failedLoginAttempts;

    @JsonIgnore
    private Instant lockedUntil;

    /** Raised to invalidate every access token issued so far. */
    @JsonIgnore
    private Integer tokenVersion;

    /** True once Google or a password-reset email proved the user controls this address. Signup alone does not. */
    @JsonIgnore
    private Boolean emailVerified;

    /** Emails a few days before a subscription renews. Null (never changed) means on. */
    private Boolean subscriptionAlerts;

    @Override
    public String toString() {
        // Deliberately excludes the password hash.
        return "UserModel{id=" + id + ", email='" + email + "'}";
    }

    public void setIsOauthUser(boolean b) {
        this.isOauthUser = b;
    }

    public int tokenVersionOrZero() {
        return tokenVersion == null ? 0 : tokenVersion;
    }

    public void revokeAccessTokens() {
        tokenVersion = tokenVersionOrZero() + 1;
    }

    public boolean wantsSubscriptionAlerts() {
        return !Boolean.FALSE.equals(subscriptionAlerts);
    }

    public boolean hasVerifiedEmail() {
        return Boolean.TRUE.equals(emailVerified);
    }

    public int failedAttempts() {
        return failedLoginAttempts == null ? 0 : failedLoginAttempts;
    }
}

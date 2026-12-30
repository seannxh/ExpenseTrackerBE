package com.springboot.api.expensetracker.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import jakarta.persistence.*;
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

    /** The wide picture behind the profile picture. */
    private String backgroundUrl;

    private Instant createdAt;

    // Null means "not set"; existing rows load with null.
    @Column(precision = 12, scale = 2)
    private BigDecimal monthlyTakeHome;

    // Boxed so rows created before these columns existed (NULL) still load.
    @JsonIgnore
    private Integer failedLoginAttempts;

    @JsonIgnore
    private Instant lockedUntil;

    /** True once Google or a password-reset email proved the user controls this address. Signup alone does not. */
    @JsonIgnore
    private Boolean emailVerified;

    /** Emails a few days before a subscription renews. Null (never changed) means on. */
    private Boolean subscriptionAlerts;

    /** "light" or "dark". Null means they never chose, so each device follows its own setting. */
    @Column(length = 8)
    private String theme;

    // What mutual followers can see on this person's profile. Null (never changed) means the default:
    // photos, posts and comments shown; net worth and spending hidden.
    private Boolean sharePhotos;
    private Boolean shareNetWorth;
    private Boolean shareSpending;
    private Boolean sharePosts;
    private Boolean shareComments;
    private Boolean shareLevel;

    @Override
    public String toString() {
        // Deliberately excludes the password hash.
        return "UserModel{id=" + id + ", email='" + email + "'}";
    }

    public void setIsOauthUser(boolean b) {
        this.isOauthUser = b;
    }

    public boolean wantsSubscriptionAlerts() {
        return !Boolean.FALSE.equals(subscriptionAlerts);
    }

    public boolean sharesPhotos() {
        return !Boolean.FALSE.equals(sharePhotos);
    }

    public boolean sharesNetWorth() {
        return Boolean.TRUE.equals(shareNetWorth);
    }

    public boolean sharesSpending() {
        return Boolean.TRUE.equals(shareSpending);
    }

    public boolean sharesPosts() {
        return !Boolean.FALSE.equals(sharePosts);
    }

    public boolean sharesComments() {
        return !Boolean.FALSE.equals(shareComments);
    }

    public boolean sharesLevel() {
        return !Boolean.FALSE.equals(shareLevel);
    }

    public boolean hasVerifiedEmail() {
        return Boolean.TRUE.equals(emailVerified);
    }

    public int failedAttempts() {
        return failedLoginAttempts == null ? 0 : failedLoginAttempts;
    }
}

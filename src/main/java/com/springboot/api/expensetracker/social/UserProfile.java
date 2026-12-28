package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.model.UserModel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * The public side of an account: the @username other people see in place of the person's name and email.
 * The database deletes it with its account.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "user_profiles",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_user_profiles_user", columnNames = "user_id"),
                @UniqueConstraint(name = "uk_user_profiles_username", columnNames = "username")})
public class UserProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, columnDefinition = "BIGINT")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private UserModel user;

    @Column(name = "user_id", insertable = false, updatable = false)
    private Long userId;

    /** Always lowercase; see {@link UsernameRules}. */
    @Column(nullable = false, length = UsernameRules.MAX_LENGTH)
    private String username;

    /** When the person last picked a username themselves. Null while they still have the one we made up. */
    private Instant usernameChangedAt;

    @Column(nullable = false)
    private Instant createdAt;
}

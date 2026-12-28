package com.springboot.api.expensetracker.community;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import jakarta.persistence.*;
import java.time.Instant;

/** A deal someone saved to come back to (Save and Favorite in the app are the same thing). Private to them. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "deal_saves",
        uniqueConstraints = @UniqueConstraint(name = "uk_deal_save_post_user", columnNames = {"postId", "userId"}),
        indexes = @Index(name = "ix_deal_saves_user", columnList = "userId,createdAt"))
public class DealSave {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long postId;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false)
    private Instant createdAt;
}

package com.springboot.api.expensetracker.profile;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** An uploaded profile picture or cover photo. Shown only to whoever can see the profile's photos. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "profile_images",
        uniqueConstraints = @UniqueConstraint(name = "uk_profile_images_user_kind", columnNames = {"userId", "kind"}))
public class ProfileImage {

    public enum Kind { AVATAR, COVER }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Kind kind;

    @Column(nullable = false, length = 20)
    private String contentType;

    @Lob
    @Basic(fetch = FetchType.LAZY)
    @Column(nullable = false, length = Integer.MAX_VALUE)
    private byte[] data;

    @Column(nullable = false)
    private Instant updatedAt;
}

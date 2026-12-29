package com.springboot.api.expensetracker.profile;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** A photo uploaded for a home or car. Seen by whoever may see that asset, and nobody else. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "asset_photos")
public class AssetPhoto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long assetId;

    @Column(nullable = false, length = 20)
    private String contentType;

    @Lob
    @Basic(fetch = FetchType.LAZY)
    @Column(nullable = false, length = Integer.MAX_VALUE)
    private byte[] data;

    @Column(nullable = false)
    private Instant updatedAt;
}

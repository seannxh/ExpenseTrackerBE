package com.springboot.api.expensetracker.community;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import jakarta.persistence.*;

/**
 * The one photo on a deal. Kept in the database for now so no storage service is needed; the app shrinks photos to
 * well under {@link #MAX_BYTES} before upload. Moving to object storage later only changes this class and its repository.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "deal_images", uniqueConstraints = @UniqueConstraint(name = "uk_deal_image_post", columnNames = "postId"))
public class DealImage {

    public static final int MAX_BYTES = 1_500_000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long postId;

    @Column(nullable = false, length = 20)
    private String contentType;

    @Lob
    @Basic(fetch = FetchType.LAZY)
    // A length this large makes Hibernate 6 use LONGBLOB on MySQL, as Hibernate 5 did. Without it the column would be
    // TINYBLOB, which holds only 255 bytes.
    @Column(nullable = false, length = Integer.MAX_VALUE)
    private byte[] data;
}

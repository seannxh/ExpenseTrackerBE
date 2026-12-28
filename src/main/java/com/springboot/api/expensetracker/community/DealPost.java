package com.springboot.api.expensetracker.community;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** A deal someone found, tagged with one of the app's spending categories so feeds can match it to what people spend on. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "deal_posts", indexes = {
        @Index(name = "ix_deal_posts_status_created", columnList = "status,createdAt"),
        @Index(name = "ix_deal_posts_status_score", columnList = "status,score"),
        @Index(name = "ix_deal_posts_author", columnList = "authorId")})
public class DealPost {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long authorId;

    @Column(nullable = false, length = DealPostRequest.MAX_TITLE)
    private String title;

    @Column(length = DealPostRequest.MAX_BODY)
    private String body;

    @Column(nullable = false, length = 100)
    private String category;

    @Column(nullable = false, length = DealPostRequest.MAX_STORE)
    private String store;

    @Column(length = DealPostRequest.MAX_URL)
    private String url;

    /** Deal price in US dollars; null when the deal isn't a single price (e.g. "20% off"). */
    @Column(precision = 12, scale = 2)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)

    @JdbcTypeCode(SqlTypes.VARCHAR) // a plain varchar, as before Hibernate 6, not a MySQL ENUM
    @Column(nullable = false, length = 20)
    private DealChannel channel;

    /** Optional YouTube, TikTok or Instagram link, shown as an embed. See {@link VideoLinks}. */
    @Column(length = DealPostRequest.MAX_URL)
    private String videoUrl;

    /** True when a photo is stored in {@code deal_images}. Kept here so the feed needs no extra query. */
    @Column(nullable = false)
    private boolean hasImage;

    @Column(length = DealPostRequest.MAX_CITY)
    private String city;

    /** Last day the deal is good; null when unknown. Expired posts drop out of feeds. */
    private LocalDate expiresOn;

    @Enumerated(EnumType.STRING)

    @JdbcTypeCode(SqlTypes.VARCHAR) // a plain varchar, as before Hibernate 6, not a MySQL ENUM
    @Column(nullable = false, length = 20)
    private DealStatus status = DealStatus.VISIBLE;

    /** Sum of votes, kept on the row so the Top feed can sort without a join. Changed only by atomic updates. */
    @Column(nullable = false)
    private int score;

    /** Filled in by the comments PR; kept here so the feed can show it without a count query. */
    @Column(nullable = false)
    private int commentCount;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant updatedAt;
}

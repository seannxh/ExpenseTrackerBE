package com.springboot.api.expensetracker.pricewatch;

import com.springboot.api.expensetracker.model.UserModel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import javax.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One thing the user bought and wants watched for a price drop until the store stops refunding the difference.
 * The database removes these rows when their user is deleted, so account deletion needs no extra code.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "watched_items", indexes = @Index(name = "ix_watched_items_user", columnList = "user_id"))
public class WatchedItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, columnDefinition = "BIGINT")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private UserModel user;

    /** The expense this item came from, if any. Not a foreign key: deleting the expense keeps the watch. */
    private Long expenseId;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false, length = 100)
    private String store;

    /** Link to the product page. Only used to work out the store's product number; Ledgerly never opens it. */
    @Column(length = 500)
    private String productUrl;

    /** The store's own product number (a Best Buy SKU), which automatic price checks look up. */
    @Column(length = 30)
    private String sku;

    /** When an automatic price check last read this item's price. */
    private Instant lastCheckedAt;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal pricePaid;

    @Column(nullable = false)
    private LocalDate purchasedOn;

    /** Last day the store takes it back. Set by the user, or guessed from {@link StoreRules}. */
    private LocalDate returnBy;

    /** Last day the store refunds a drop in its own price, or null when it doesn't. */
    private LocalDate priceAdjustBy;

    /** Lowest price seen since buying, entered by the user for now. */
    @Column(precision = 12, scale = 2)
    private BigDecimal lowestSeenPrice;

    private Instant lowestSeenAt;

    /** The low price the last drop email was about, so the same drop isn't emailed twice. */
    @Column(precision = 12, scale = 2)
    private BigDecimal dropEmailedPrice;

    /** The claim deadline the last reminder email was about. A new deadline (return after price adjust) gets its own. */
    private LocalDate reminderSentFor;

    @Column(nullable = false)
    private Instant createdAt;
}

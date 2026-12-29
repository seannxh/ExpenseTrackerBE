package com.springboot.api.expensetracker.profile;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/** Something a person owns or owes, shown on their profile and counted in their net worth. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "assets", indexes = @Index(name = "ix_assets_user", columnList = "userId"))
public class Asset {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AssetType type;

    @Column(nullable = false, length = AssetRequest.MAX_NAME)
    private String name;

    /** What it's worth, or for a debt, what is owed. Cents exactly. */
    @Column(name = "current_value", nullable = false, precision = 12, scale = 2)
    private BigDecimal value;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AssetSource source = AssetSource.MANUAL;

    /** The linked account's id once it syncs from Plaid. Null for manual assets. */
    @Column(length = 100)
    private String externalId;

    /** Mutual followers see it only when this is on. Off by default. */
    @Column(nullable = false)
    private boolean showOnProfile;

    /** A home's street address, used for the value estimate. Never shown to anyone else. */
    @Column(length = AssetRequest.MAX_ADDRESS)
    private String address;

    /** What is left on the mortgage or car loan. */
    @Column(precision = 12, scale = 2)
    private BigDecimal loanBalance;

    /** Yearly interest rate in percent, such as 6.125. */
    @Column(precision = 6, scale = 3)
    private BigDecimal interestRate;

    private Integer paymentsLeft;

    /** The monthly mortgage or loan payment. */
    @Column(precision = 12, scale = 2)
    private BigDecimal monthlyPayment;

    private Integer purchaseYear;

    /** A photo of the home or car: the owner's own link, or one found for the car's year and model. */
    @Column(length = 255)
    private String imageUrl;

    /** Home details sent with the estimate request; they make it closer. */
    private Integer bedrooms;

    @Column(precision = 3, scale = 1)
    private BigDecimal bathrooms;

    private Integer squareFeet;

    /** When a photo was last uploaded for this asset; null when there is none. */
    private Instant photoUpdatedAt;

    /** House, townhouse, condo and so on; null until the owner picks one, and then the estimate doesn't guess. */
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private HomeType homeType;

    /** How long the mortgage or loan runs, such as 30. */
    private Integer loanTermYears;

    /** What was borrowed at the start, and the month the loan started. The app works out the rest from these. */
    @Column(precision = 12, scale = 2)
    private BigDecimal loanOriginal;

    private java.time.LocalDate loanStart;

    /** For crypto: CoinGecko's id for the coin (such as "ethereum"), how much is held, and what it cost in all. */
    @Column(length = 60)
    private String coinId;

    @Column(length = 20)
    private String coinSymbol;

    @Column(precision = 28, scale = 10)
    private BigDecimal quantity;

    @Column(precision = 12, scale = 2)
    private BigDecimal costBasis;

    /** A public wallet address on {@link #walletChain} that the holdings are read from. Only the owner sees it. */
    @Column(length = 120)
    private String walletAddress;

    @Column(length = 20)
    private String walletChain;

    /** What the wallet held at the last read, as JSON: coin, network, amount and dollar value. */
    @Column(length = 4000)
    private String walletHoldings;

    /** A home's address in parts; {@link #address} is built from them for the value estimate. */
    @Column(length = 120)
    private String street;

    @Column(length = 30)
    private String unit;

    @Column(length = 80)
    private String city;

    @Column(length = 2)
    private String state;

    @Column(length = 10)
    private String zip;

    /** A car's color, as the owner wrote it. */
    @Column(length = 30)
    private String color;

    /** When the value last came from an estimate. Null when it was typed in. */
    private Instant valuedAt;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;
}

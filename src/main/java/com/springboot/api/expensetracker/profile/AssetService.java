package com.springboot.api.expensetracker.profile;

import com.springboot.api.expensetracker.bank.BankService;
import com.springboot.api.expensetracker.bank.PlaidClient;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.Money;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

@Service
public class AssetService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AssetService.class);

    /** Free RentCast plans allow few lookups a month, so one home can be re-valued once a day. */
    static final Duration REVALUE_COOLDOWN = Duration.ofMinutes(10);
    static final int MAX_ASSETS = 50;

    private final AssetRepository assets;
    private final UserRepository users;
    private final HomeValuationClient valuations;
    private final BankService banks;
    private final CarPhotoClient photos;
    private final CryptoPriceService prices;
    private final WalletService wallets;
    private final AssetPhotoRepository assetPhotos;
    private final NetWorthHistoryService history;
    private final Clock clock;

    /** Plaid investment subtypes that are retirement accounts; any other investment account is a brokerage. */
    static final Set<String> RETIREMENT_SUBTYPES = Set.of("401k", "401a", "403b", "457b", "ira", "roth", "roth 401k",
            "sep ira", "simple ira", "sarsep", "keogh", "pension", "retirement", "thrift savings plan", "profit sharing plan",
            "non-taxable brokerage account");

    public AssetService(AssetRepository assets, UserRepository users, HomeValuationClient valuations, BankService banks,
                        CarPhotoClient photos, CryptoPriceService prices, WalletService wallets,
                        AssetPhotoRepository assetPhotos, NetWorthHistoryService history) {
        this.history = history;
        this.assetPhotos = assetPhotos;
        this.wallets = wallets;
        this.photos = photos;
        this.prices = prices;
        this.assets = assets;
        this.users = users;
        this.valuations = valuations;
        this.banks = banks;
        this.clock = Clock.systemUTC();
    }

    @Transactional
    /** Your assets at their saved values. Fast: no wallet or price lookups, so the page can show right away. */
    public NetWorthResponse mine(String email) {
        Long userId = requireUser(email).getId();
        return remember(userId, summarize(assets.findByUserIdOrderByCreatedAtAscIdAsc(userId), AssetResponse::ownerView));
    }

    /** Saves today's point for the chart; a failure there never stops the page. */
    private NetWorthResponse remember(Long userId, NetWorthResponse worth) {
        try {
            history.record(userId, worth);
        } catch (RuntimeException e) {
            log.warn("Couldn't save today's net worth point: {}", e.getMessage());
        }
        return worth;
    }

    /** The same, after re-reading wallets and re-pricing crypto. The page asks for this once it's showing. */
    public NetWorthResponse withFreshCrypto(String email) {
        Long userId = requireUser(email).getId();
        return remember(userId, summarize(refreshCrypto(assets.findByUserIdOrderByCreatedAtAscIdAsc(userId)),
                AssetResponse::ownerView));
    }

    /** Re-reads wallets and re-prices crypto at the latest (cached) prices. Anything that can't be read keeps its value. */
    public List<Asset> refreshCrypto(List<Asset> list) {
        List<Asset> crypto = list.stream().filter(a -> a.getType() == AssetType.CRYPTO).toList();
        if (crypto.isEmpty()) {
            return list;
        }
        Map<Asset, List<WalletService.Holding>> read = new IdentityHashMap<>();
        Set<String> coins = new HashSet<>();
        for (Asset a : crypto) {
            if (a.getWalletAddress() != null) {
                WalletService.Chain.parse(a.getWalletChain()).flatMap(c -> wallets.read(c, a.getWalletAddress()))
                        .ifPresent(h -> read.put(a, h));
                read.getOrDefault(a, List.of()).forEach(h -> coins.add(h.coinId()));
                WalletHoldings.read(a.getWalletHoldings()).forEach(h -> coins.add(h.coinId()));
            } else if (a.getCoinId() != null) {
                coins.add(a.getCoinId());
            }
        }
        Map<String, BigDecimal> usd = coins.isEmpty() ? Map.of() : prices.usd(coins);
        Instant now = Instant.now(clock);
        for (Asset a : crypto) {
            BigDecimal value = null;
            if (a.getWalletAddress() != null) {
                List<WalletService.Holding> held = read.containsKey(a) ? read.get(a) : WalletHoldings.asHoldings(a.getWalletHoldings());
                List<WalletHoldings.Priced> priced = WalletHoldings.price(held, usd);
                String json = WalletHoldings.write(priced);
                if (!priced.isEmpty() || read.containsKey(a)) {
                    value = WalletHoldings.total(priced);
                    if (!json.equals(a.getWalletHoldings())) {
                        a.setWalletHoldings(json);
                        assets.save(a);
                    }
                }
            } else if (usd.get(a.getCoinId()) != null && a.getQuantity() != null) {
                value = Money.of(usd.get(a.getCoinId()).multiply(a.getQuantity()));
            }
            if (value != null && value.compareTo(a.getValue()) != 0) {
                a.setValue(value);
                a.setValuedAt(now);
                assets.save(a);
            }
        }
        return list;
    }

    @Transactional
    public AssetResponse create(AssetRequest request, String email) {
        UserModel user = requireUser(email);
        if (assets.findByUserIdOrderByCreatedAtAscIdAsc(user.getId()).size() >= MAX_ASSETS) {
            throw ApiException.badRequest("You can add up to " + MAX_ASSETS + " assets");
        }
        Asset asset = new Asset();
        asset.setUserId(user.getId());
        asset.setCreatedAt(Instant.now(clock));
        apply(asset, request);
        return AssetResponse.ownerView(assets.save(asset));
    }

    @Transactional
    public AssetResponse update(Long id, AssetRequest request, String email) {
        Asset asset = requireOwn(id, email);
        apply(asset, request);
        return AssetResponse.ownerView(assets.save(asset));
    }

    @Transactional
    public void delete(Long id, String email) {
        Asset asset = requireOwn(id, email);
        assetPhotos.deleteByAssetId(asset.getId());
        assets.delete(asset);
    }

    /**
     * Reads the balances of linked accounts (401k, Roth IRA, brokerage, savings, credit cards, loans) and returns the
     * net worth. Free: it uses Plaid's own last known balances. A mortgage is skipped, since it belongs on the home.
     *
     * @param force read every login now and bring in accounts that aren't here yet, for the Sync button. Without it,
     *              only accounts already here are updated, so one the user deleted doesn't come back by itself.
     */
    public NetWorthResponse syncLinked(boolean force, String email) {
        refreshLinked(requireUser(email).getId(), force);
        return force ? withFreshCrypto(email) : mine(email);
    }

    /** The reading part of {@link #syncLinked}, without working out the net worth. */
    public void refreshLinked(Long userId, boolean force) {
        // Plaid first, because it can take seconds: an edit made meanwhile must not be saved over with an old copy.
        List<BankService.AccountBalance> balances = banks.balances(userId, force);
        if (balances.isEmpty()) {
            return;
        }
        Map<String, Asset> linked = new HashMap<>();
        assets.findByUserIdOrderByCreatedAtAscIdAsc(userId).stream()
                .filter(a -> a.getSource() == AssetSource.PLAID && a.getExternalId() != null)
                .forEach(a -> linked.put(a.getExternalId(), a));
        Instant now = Instant.now(clock);
        for (BankService.AccountBalance b : balances) {
            PlaidClient.Account account = b.account();
            AssetType type = typeOf(account);
            if (type == null || account.current() == null) {
                continue;
            }
            Asset asset = linked.get(account.id());
            if (asset == null && !force) {
                continue;
            }
            if (asset == null) {
                asset = new Asset();
                asset.setUserId(userId);
                asset.setSource(AssetSource.PLAID);
                asset.setExternalId(account.id());
                asset.setCreatedAt(now);
                asset.setType(type);
                String name = b.institution() + " " + account.name()
                        + (account.mask().isBlank() ? "" : " ••" + account.mask());
                asset.setName(name.length() > AssetRequest.MAX_NAME ? name.substring(0, AssetRequest.MAX_NAME) : name);
            }
            asset.setValue(Money.of(account.current().abs()));
            asset.setValuedAt(now);
            asset.setUpdatedAt(now);
            assets.save(asset);
        }
    }

    /** What a Plaid account counts as, or null for one we leave out. */
    static AssetType typeOf(PlaidClient.Account account) {
        String subtype = account.subtype().toLowerCase(Locale.ROOT);
        return switch (account.type().toLowerCase(Locale.ROOT)) {
            case "investment", "brokerage" -> RETIREMENT_SUBTYPES.contains(subtype) ? AssetType.RETIREMENT : AssetType.INVESTMENT;
            case "depository" -> AssetType.CASH;
            case "credit" -> AssetType.CREDIT_CARD;
            case "loan" -> subtype.equals("mortgage") || subtype.equals("home equity") ? null : AssetType.LOAN;
            default -> null;
        };
    }

    /** Finds a photo of the car from its year and model (free, from Wikimedia Commons) and saves it. */
    @Transactional
    public AssetResponse findCarPhoto(Long id, String email) {
        Asset asset = requireOwn(id, email);
        if (asset.getType() != AssetType.VEHICLE) {
            throw ApiException.badRequest("Only a car can get a photo this way");
        }
        String query = (asset.getPurchaseYear() == null ? "" : asset.getPurchaseYear() + " ") + asset.getName()
                + (asset.getColor() == null ? "" : " " + asset.getColor());
        String url = photos.find(query).or(() -> photos.find(asset.getName()))
                .orElseThrow(() -> ApiException.notFound("We couldn't find a photo of that car. You can paste a link instead."));
        asset.setImageUrl(url);
        asset.setUpdatedAt(Instant.now(clock));
        return AssetResponse.ownerView(assets.save(asset));
    }

    /** Saves a JPEG, PNG or WebP photo for your home or car, replacing the old one. */
    @Transactional
    public AssetResponse uploadPhoto(Long id, byte[] data, String email) {
        Asset asset = requireOwn(id, email);
        if (asset.getType() != AssetType.HOME && asset.getType() != AssetType.VEHICLE) {
            throw ApiException.badRequest("Only a home or a car can have a photo");
        }
        if (data.length == 0 || data.length > ShowcaseService.MAX_PHOTO_BYTES) {
            throw ApiException.badRequest("Photos can be up to 1.5 MB");
        }
        String type = ShowcaseService.imageType(data);
        if (type == null) {
            throw ApiException.badRequest("Use a JPEG, PNG or WebP photo");
        }
        Instant now = Instant.now(clock);
        AssetPhoto photo = assetPhotos.findByAssetId(asset.getId()).orElseGet(AssetPhoto::new);
        photo.setAssetId(asset.getId());
        photo.setContentType(type);
        photo.setData(data);
        photo.setUpdatedAt(now);
        assetPhotos.save(photo);
        asset.setPhotoUpdatedAt(now);
        asset.setUpdatedAt(now);
        return AssetResponse.ownerView(assets.save(asset));
    }

    @Transactional(readOnly = true)
    public AssetPhoto ownPhoto(Long id, String email) {
        Asset asset = requireOwn(id, email);
        return assetPhotos.findByAssetId(asset.getId()).orElseThrow(() -> ApiException.notFound("No photo"));
    }

    @Transactional
    public AssetResponse removePhoto(Long id, String email) {
        Asset asset = requireOwn(id, email);
        assetPhotos.deleteByAssetId(asset.getId());
        asset.setPhotoUpdatedAt(null);
        asset.setUpdatedAt(Instant.now(clock));
        return AssetResponse.ownerView(assets.save(asset));
    }

    /** Asks the valuation provider what the home is worth now, and saves that as its value. */
    @Transactional
    public RevalueResponse revalue(Long id, String email) {
        Asset asset = requireOwn(id, email);
        if (asset.getType() != AssetType.HOME) {
            throw ApiException.badRequest("Only a home can be re-valued");
        }
        if (asset.getAddress() == null || asset.getAddress().isBlank()) {
            throw ApiException.badRequest("Add the home's address first");
        }
        if (!valuations.isConfigured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Home value estimates aren't set up yet");
        }
        Instant now = Instant.now(clock);
        if (asset.getValuedAt() != null && asset.getValuedAt().plus(REVALUE_COOLDOWN).isAfter(now)) {
            throw ApiException.tooManyRequests("This home was just re-valued. Try again in a few minutes.");
        }
        HomeValuationClient.Estimate estimate;
        try {
            estimate = valuations.estimate(new HomeValuationClient.Property(asset.getAddress(), asset.getBedrooms(),
                            asset.getBathrooms(), asset.getSquareFeet(), asset.getHomeType()))
                    .orElseThrow(() -> ApiException.notFound("We couldn't find an estimate for that address"));
        } catch (HomeValuationClient.LookupFailed e) {
            log.warn("Home value lookup failed: {}", e.getMessage());
            throw switch (e.reason()) {
                case KEY_REJECTED -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "RentCast didn't accept the API key. Check that RENTCAST_API_KEY on the server matches your key and that the key is active in your RentCast dashboard.");
                case LIMIT_REACHED -> ApiException.tooManyRequests(
                        "This month's free home value lookups are used up. Try again next month.");
                case UNAVAILABLE -> new ApiException(HttpStatus.BAD_GATEWAY,
                        "RentCast isn't answering right now. Try again in a few minutes.");
            };
        }
        // The owner's own value stays until they choose to use the estimate.
        asset.setValuedAt(now);
        return new RevalueResponse(AssetResponse.ownerView(assets.save(asset)), estimate.value(), estimate.low(),
                estimate.high(), estimate.matchedAddress());
    }

    /** Net worth over the given assets, with each one shown the way {@code view} says. */
    static NetWorthResponse summarize(List<Asset> list, Function<Asset, AssetResponse> view) {
        BigDecimal owned = Money.ZERO;
        BigDecimal owed = Money.ZERO;
        for (Asset a : list) {
            if (a.getType().isDebt()) {
                owed = owed.add(a.getValue());
            } else {
                owned = owned.add(a.getValue());
                if (a.getLoanBalance() != null) {
                    owed = owed.add(a.getLoanBalance());
                }
            }
        }
        return new NetWorthResponse(owned, owed, owned.subtract(owed), list.stream().map(view).toList());
    }

    private void apply(Asset asset, AssetRequest r) {
        asset.setType(r.type());
        asset.setName(r.name().trim());
        asset.setValue(Money.of(r.value()));
        if (r.showOnProfile() != null) {
            asset.setShowOnProfile(r.showOnProfile());
        }
        boolean home = r.type() == AssetType.HOME;
        boolean loan = r.type().canHaveLoan();
        String street = home ? blankToNull(r.street()) : null;
        if (street != null) {
            if (blankToNull(r.city()) == null || blankToNull(r.state()) == null || blankToNull(r.zip()) == null) {
                throw ApiException.badRequest("Add the city, state and zip code too");
            }
            asset.setStreet(street);
            asset.setUnit(blankToNull(r.unit()));
            asset.setCity(r.city().trim());
            asset.setState(r.state().trim().toUpperCase(Locale.ROOT));
            asset.setZip(r.zip().trim());
            asset.setAddress(street + (asset.getUnit() == null ? "" : " " + asset.getUnit()) + ", " + asset.getCity() + ", "
                    + asset.getState() + " " + asset.getZip());
        } else {
            asset.setStreet(null);
            asset.setUnit(null);
            asset.setCity(null);
            asset.setState(null);
            asset.setZip(null);
            asset.setAddress(home && r.address() != null && !r.address().isBlank() ? r.address().trim() : null);
        }
        asset.setLoanBalance(loan ? Money.of(r.loanBalance()) : null);
        asset.setInterestRate(loan || r.type().isDebt() ? r.interestRate() : null);
        asset.setPaymentsLeft(loan || r.type().isDebt() ? r.paymentsLeft() : null);
        asset.setMonthlyPayment(loan || r.type().isDebt() ? Money.of(r.monthlyPayment()) : null);
        asset.setPurchaseYear(r.purchaseYear());
        if (r.imageUrl() != null) {
            asset.setImageUrl(r.imageUrl().isBlank() ? null : r.imageUrl().trim());
        }
        asset.setBedrooms(home ? r.bedrooms() : null);
        asset.setBathrooms(home ? r.bathrooms() : null);
        asset.setSquareFeet(home ? r.squareFeet() : null);
        asset.setHomeType(home ? r.homeType() : null);
        asset.setLoanTermYears(loan || r.type().isDebt() ? r.loanTermYears() : null);
        asset.setLoanOriginal(loan || r.type().isDebt() ? Money.of(r.loanOriginal()) : null);
        asset.setLoanStart(loan || r.type().isDebt() ? r.loanStart() : null);
        boolean crypto = r.type() == AssetType.CRYPTO;
        String wallet = crypto && r.walletAddress() != null && !r.walletAddress().isBlank() ? r.walletAddress().trim() : null;
        if (crypto && wallet == null && (r.coinId() == null || r.coinId().isBlank() || r.quantity() == null)) {
            throw ApiException.badRequest("Pick a coin and enter how much you hold, or add a wallet address");
        }
        if (wallet != null) {
            WalletService.Chain chain = WalletService.Chain.parse(r.walletChain())
                    .orElseThrow(() -> ApiException.badRequest("Pick the wallet's network"));
            if (!chain.validAddress(wallet)) {
                throw ApiException.badRequest("That doesn't look like a " + chain.label + " address");
            }
            boolean same = wallet.equals(asset.getWalletAddress()) && chain.name().equals(asset.getWalletChain());
            List<WalletService.Holding> held = wallets.read(chain, wallet)
                    .or(() -> same ? Optional.of(WalletHoldings.asHoldings(asset.getWalletHoldings())) : Optional.empty())
                    .orElseThrow(() -> ApiException.badRequest("Couldn't read that wallet just now. Try again in a minute"));
            Set<String> ids = new HashSet<>();
            held.forEach(h -> ids.add(h.coinId()));
            List<WalletHoldings.Priced> priced = WalletHoldings.price(held, ids.isEmpty() ? Map.of() : prices.usd(ids));
            asset.setWalletAddress(wallet);
            asset.setWalletChain(chain.name());
            asset.setWalletHoldings(WalletHoldings.write(priced));
            asset.setCoinId(chain.coinId);
            asset.setCoinSymbol(chain.symbol);
            asset.setQuantity(null);
            asset.setCostBasis(Money.of(r.costBasis()));
            asset.setValue(WalletHoldings.total(priced));
            asset.setValuedAt(Instant.now(clock));
        } else {
            asset.setWalletAddress(null);
            asset.setWalletChain(null);
            asset.setWalletHoldings(null);
            asset.setCoinId(crypto ? r.coinId() : null);
            asset.setCoinSymbol(crypto && r.coinSymbol() != null ? r.coinSymbol().trim().toUpperCase(Locale.ROOT) : null);
            asset.setQuantity(crypto ? r.quantity().stripTrailingZeros() : null);
            asset.setCostBasis(crypto ? Money.of(r.costBasis()) : null);
            if (crypto) {
                BigDecimal price = prices.usd(List.of(r.coinId())).get(r.coinId());
                if (price != null) {
                    asset.setValue(Money.of(price.multiply(asset.getQuantity())));
                    asset.setValuedAt(Instant.now(clock));
                }
            }
        }
        asset.setColor(r.type() == AssetType.VEHICLE && r.color() != null && !r.color().isBlank() ? r.color().trim() : null);
        asset.setUpdatedAt(Instant.now(clock));
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private Asset requireOwn(Long id, String email) {
        return assets.findByIdAndUserId(id, requireUser(email).getId())
                .orElseThrow(() -> ApiException.notFound("Asset not found"));
    }

    private UserModel requireUser(String email) {
        return users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
    }
}

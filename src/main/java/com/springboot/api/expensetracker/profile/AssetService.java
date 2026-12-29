package com.springboot.api.expensetracker.profile;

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
import java.util.List;
import java.util.function.Function;

@Service
public class AssetService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AssetService.class);

    /** Free RentCast plans allow few lookups a month, so one home can be re-valued once a day. */
    static final Duration REVALUE_COOLDOWN = Duration.ofDays(1);
    static final int MAX_ASSETS = 50;

    private final AssetRepository assets;
    private final UserRepository users;
    private final HomeValuationClient valuations;
    private final Clock clock;

    public AssetService(AssetRepository assets, UserRepository users, HomeValuationClient valuations) {
        this.assets = assets;
        this.users = users;
        this.valuations = valuations;
        this.clock = Clock.systemUTC();
    }

    public NetWorthResponse mine(String email) {
        return summarize(assets.findByUserIdOrderByCreatedAtAscIdAsc(requireUser(email).getId()),
                AssetResponse::ownerView);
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
        assets.delete(requireOwn(id, email));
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
            throw ApiException.tooManyRequests("This home was re-valued in the last day. Try again tomorrow.");
        }
        HomeValuationClient.Estimate estimate;
        try {
            estimate = valuations.estimate(asset.getAddress())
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
        BigDecimal previous = asset.getValue();
        asset.setValue(estimate.value());
        asset.setValuedAt(now);
        asset.setUpdatedAt(now);
        return new RevalueResponse(AssetResponse.ownerView(assets.save(asset)), previous, estimate.low(),
                estimate.high());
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
        asset.setAddress(home && r.address() != null && !r.address().isBlank() ? r.address().trim() : null);
        asset.setLoanBalance(loan ? Money.of(r.loanBalance()) : null);
        asset.setInterestRate(loan || r.type().isDebt() ? r.interestRate() : null);
        asset.setPaymentsLeft(loan || r.type().isDebt() ? r.paymentsLeft() : null);
        asset.setPurchaseYear(r.purchaseYear());
        asset.setUpdatedAt(Instant.now(clock));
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

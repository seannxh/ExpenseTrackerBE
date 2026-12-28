package com.springboot.api.expensetracker.bank;

import com.springboot.api.expensetracker.dto.ExpenseResponse;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.Deposit;
import com.springboot.api.expensetracker.model.ExpenseModel;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.DepositRepository;
import com.springboot.api.expensetracker.repository.ExpenseRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Connects banks through Plaid and turns settled purchases into expenses.
 *
 * <p>Pending purchases wait until they settle: their amount can still change (tips, holds) and the settled version
 * arrives as a new transaction.
 */
@Service
public class BankService {

    private static final Logger log = LoggerFactory.getLogger(BankService.class);
    private static final Duration FRESH = Duration.ofMinutes(15);
    private static final int MAX_CONNECTIONS = 5;
    private static final int MAX_RESTARTS = 3;
    private static final int MAX_PAGES = 100;
    /** A receipt scanned on the day can settle a few days later. */
    private static final int MATCH_DAYS = 4;

    public record ConnectionView(Long id, String name, boolean needsLogin, Instant lastSyncedAt) {
    }

    public record Status(boolean enabled, List<ConnectionView> connections) {
    }

    /**
     * @param moneyIn how many deposits were added
     * @param preparing the bank is still gathering history; ask again shortly
     */
    public record SyncResult(List<ExpenseResponse> added, int moneyIn, int removed, boolean preparing, List<ConnectionView> connections) {
    }

    private record Changes(List<PlaidClient.Transaction> added, List<PlaidClient.Transaction> modified, List<String> removed,
                           String cursor) {
    }

    private final PlaidClient plaid;
    private final TokenCipher cipher;
    private final BankConnectionRepository connections;
    private final ExpenseRepository expenses;
    private final DepositRepository deposits;
    private final UserRepository users;
    private final TransactionTemplate tx;

    public BankService(PlaidClient plaid, TokenCipher cipher, BankConnectionRepository connections,
                       ExpenseRepository expenses, DepositRepository deposits, UserRepository users, TransactionTemplate tx) {
        this.plaid = plaid;
        this.cipher = cipher;
        this.connections = connections;
        this.expenses = expenses;
        this.deposits = deposits;
        this.users = users;
        this.tx = tx;
    }

    public Status status(String email) {
        return new Status(enabled(), views(requireUser(email)));
    }

    public String linkToken(Long connectionId, String email) {
        requireEnabled();
        UserModel user = requireUser(email);
        if (connectionId != null) {
            BankConnection owned = requireOwned(connectionId, user);
            return call(() -> plaid.createLinkToken(user.getId(), cipher.decrypt(owned.getEncryptedAccessToken())));
        }
        if (connections.findByUserIdOrderById(user.getId()).size() >= MAX_CONNECTIONS) {
            throw ApiException.conflict("You can connect up to " + MAX_CONNECTIONS + " banks.");
        }
        return call(() -> plaid.createLinkToken(user.getId(), null));
    }

    public Status connect(String publicToken, String institutionId, String institutionName, String email) {
        requireEnabled();
        UserModel user = requireUser(email);
        List<BankConnection> mine = connections.findByUserIdOrderById(user.getId());
        PlaidClient.Exchange exchange = call(() -> plaid.exchange(publicToken));
        // Connecting the same bank twice would record every purchase twice, so give the second one straight back.
        if (mine.size() >= MAX_CONNECTIONS || mine.stream().anyMatch(c -> c.getInstitutionId().equals(institutionId))) {
            removeQuietly(exchange.accessToken());
            throw ApiException.conflict(institutionName + " is already connected, or you have reached the limit of "
                    + MAX_CONNECTIONS + " banks.");
        }
        BankConnection c = new BankConnection();
        c.setUserId(user.getId());
        c.setInstitutionId(institutionId);
        c.setInstitutionName(institutionName);
        c.setEncryptedAccessToken(cipher.encrypt(exchange.accessToken()));
        connections.save(c);
        return status(email);
    }

    /** @param force also read banks that were checked in the last few minutes */
    public SyncResult sync(boolean force, String email) {
        requireEnabled();
        UserModel user = requireUser(email);
        List<ExpenseResponse> added = new ArrayList<>();
        List<Deposit> received = new ArrayList<>();
        int removed = 0;
        boolean preparing = false;
        for (BankConnection c : connections.findByUserIdOrderById(user.getId())) {
            boolean fresh = c.getLastSyncedAt() != null && c.getLastSyncedAt().isAfter(Instant.now().minus(FRESH));
            if (!force && (fresh || c.isNeedsLogin())) {
                continue;
            }
            try {
                // Read from the bank first, so no database transaction stays open during slow network calls.
                Changes changes = read(c);
                if (changes.cursor().isEmpty()) {
                    preparing = true;
                    continue;
                }
                int before = added.size();
                Integer gone = tx.execute(s -> apply(c.getId(), c.getSyncCursor(), changes, user, added, received));
                removed += gone == null ? 0 : gone;
                log.info("Bank sync connection={} added={} removed={}", c.getId(), added.size() - before, gone);
            } catch (PlaidException e) {
                // One bank failing must not hide purchases from the others.
                log.warn("Bank sync connection={} failed: {}", c.getId(), e.getCode());
                if ("ITEM_LOGIN_REQUIRED".equals(e.getCode())) {
                    c.setNeedsLogin(true);
                    connections.save(c);
                }
            }
        }
        return new SyncResult(added, received.size(), removed, preparing, views(user));
    }

    /** Expenses already imported stay: they are the user's history. */
    public Status disconnect(Long id, String email) {
        BankConnection c = requireOwned(id, requireUser(email));
        try {
            plaid.removeItem(cipher.decrypt(c.getEncryptedAccessToken()));
        } catch (PlaidException e) {
            // Keep our row unless Plaid no longer knows it, or we would lose the only way to end the access.
            if (!"ITEM_NOT_FOUND".equals(e.getCode()) && !"INVALID_ACCESS_TOKEN".equals(e.getCode())) {
                throw unavailable(e);
            }
        }
        connections.delete(c);
        return status(email);
    }

    /** For account deletion, which must succeed even when Plaid is down. */
    public void disconnectAll(Long userId) {
        for (BankConnection c : connections.findByUserIdOrderById(userId)) {
            try {
                removeQuietly(cipher.decrypt(c.getEncryptedAccessToken()));
            } catch (RuntimeException e) {
                log.warn("Could not end bank access for connection={}", c.getId());
            }
            connections.delete(c);
        }
    }

    private Changes read(BankConnection c) {
        String token = cipher.decrypt(c.getEncryptedAccessToken());
        for (int attempt = 1; ; attempt++) {
            try {
                List<PlaidClient.Transaction> added = new ArrayList<>();
                List<PlaidClient.Transaction> modified = new ArrayList<>();
                List<String> removed = new ArrayList<>();
                String cursor = c.getSyncCursor();
                PlaidClient.Page page;
                int pages = 0;
                do {
                    page = plaid.sync(token, cursor);
                    added.addAll(page.added());
                    modified.addAll(page.modified());
                    removed.addAll(page.removed());
                    cursor = page.nextCursor();
                } while (page.hasMore() && ++pages < MAX_PAGES);
                return new Changes(added, modified, removed, cursor);
            } catch (PlaidException e) {
                // The data changed while we were paging. Plaid requires starting over from the first cursor.
                if (!"TRANSACTIONS_SYNC_MUTATION_DURING_PAGINATION".equals(e.getCode()) || attempt >= MAX_RESTARTS) {
                    throw e;
                }
            }
        }
    }

    private int apply(Long connectionId, String readFrom, Changes changes, UserModel user, List<ExpenseResponse> out,
                      List<Deposit> received) {
        BankConnection c = connections.lockById(connectionId).orElse(null);
        if (c == null || !Objects.equals(c.getSyncCursor(), readFrom)) {
            return 0; // disconnected, or another tab already saved these
        }
        int removed = 0;
        for (String id : changes.removed()) {
            Optional<ExpenseModel> found = expenses.findByUserAndBankTransactionId(user, id);
            if (found.isPresent()) {
                if (found.get().getBankConnectionId() == null) {
                    found.get().setBankTransactionId(null); // the user recorded this one themselves
                } else {
                    expenses.delete(found.get());
                    removed++;
                }
            }
            Optional<Deposit> deposit = deposits.findByUserIdAndBankTransactionId(user.getId(), id);
            if (deposit.isPresent()) {
                deposits.delete(deposit.get());
                removed++;
            }
        }
        for (PlaidClient.Transaction t : changes.modified()) {
            expenses.findByUserAndBankTransactionId(user, t.id())
                    .filter(e -> e.getBankConnectionId() != null)
                    .ifPresent(e -> { // title and category may be the user's own wording by now
                        e.setAmount(dollars(t));
                        e.setDate(t.date());
                    });
            deposits.findByUserIdAndBankTransactionId(user.getId(), t.id()).ifPresent(d -> {
                d.setAmount(cents(t).abs());
                d.setDate(t.date());
            });
        }
        List<PlaidClient.Transaction> purchases = changes.added().stream()
                .filter(t -> !t.pending() && BankCategories.isSpending(t))
                .sorted(Comparator.comparing(PlaidClient.Transaction::date)).toList();
        if (!purchases.isEmpty()) {
            Map<String, String> known = knownCategories(user);
            Set<String> recorded = expenses.bankTransactionIds(user);
            List<ExpenseModel> fresh = new ArrayList<>();
            List<ExpenseModel> manual = new ArrayList<>(expenses.findByUserAndBankTransactionIdIsNullAndDateBetween(user,
                    purchases.get(0).date().minusDays(MATCH_DAYS), purchases.get(purchases.size() - 1).date().plusDays(MATCH_DAYS)));
            for (PlaidClient.Transaction t : purchases) {
                if (!recorded.add(t.id())) {
                    continue;
                }
                Optional<ExpenseModel> same = manual.stream()
                        .filter(e -> e.getAmount() != null && Math.abs(e.getAmount() - dollars(t)) < 0.005
                                && Math.abs(e.getDate().toEpochDay() - t.date().toEpochDay()) <= MATCH_DAYS)
                        .min(Comparator.comparingLong(e -> Math.abs(e.getDate().toEpochDay() - t.date().toEpochDay())));
                if (same.isPresent()) { // already scanned, imported or typed in
                    same.get().setBankTransactionId(t.id());
                    manual.remove(same.get());
                    continue;
                }
                ExpenseModel e = new ExpenseModel();
                e.setUser(user);
                e.setTitle(t.title().length() > 255 ? t.title().substring(0, 255) : t.title());
                e.setAmount(dollars(t));
                e.setDate(t.date());
                e.setCategory(known.getOrDefault(key(t.title()), BankCategories.categoryOf(t)));
                e.setBankTransactionId(t.id());
                e.setBankConnectionId(c.getId());
                fresh.add(e);
            }
            expenses.saveAll(fresh).forEach(e -> out.add(ExpenseResponse.from(e)));
        }
        List<PlaidClient.Transaction> moneyIn = changes.added().stream()
                .filter(t -> !t.pending() && BankCategories.isMoneyIn(t)).toList();
        if (!moneyIn.isEmpty()) {
            received.addAll(deposits.saveAll(newDeposits(moneyIn, user.getId())));
        }
        c.setSyncCursor(changes.cursor());
        c.setLastSyncedAt(Instant.now());
        c.setNeedsLogin(false);
        return removed;
    }

    /** Skips anything already recorded; a matching entry the user typed in is linked instead of repeated. */
    private List<Deposit> newDeposits(List<PlaidClient.Transaction> moneyIn, Long userId) {
        Set<String> recorded = deposits.bankTransactionIds(userId);
        List<Deposit> manual = new ArrayList<>(deposits.findByUserIdAndBankTransactionIdIsNull(userId));
        List<Deposit> fresh = new ArrayList<>();
        for (PlaidClient.Transaction t : moneyIn) {
            if (!recorded.add(t.id())) {
                continue;
            }
            Optional<Deposit> same = manual.stream().filter(d -> d.getAmount().compareTo(cents(t).abs()) == 0
                    && Math.abs(d.getDate().toEpochDay() - t.date().toEpochDay()) <= MATCH_DAYS).findFirst();
            if (same.isPresent()) {
                same.get().setBankTransactionId(t.id());
                manual.remove(same.get());
                continue;
            }
            Deposit d = new Deposit();
            d.setUserId(userId);
            d.setTitle(t.title().length() > 255 ? t.title().substring(0, 255) : t.title());
            d.setAmount(cents(t).abs());
            d.setKind(BankCategories.kindOfMoneyIn(t));
            d.setDate(t.date());
            d.setBankTransactionId(t.id());
            fresh.add(d);
        }
        return fresh;
    }

    /** What the user last called each merchant beats the bank's guess. */
    private Map<String, String> knownCategories(UserModel user) {
        Map<String, String> known = new HashMap<>();
        for (Object[] row : expenses.titlesAndCategories(user)) {
            if (row[0] != null && row[1] != null) {
                known.put(key((String) row[0]), (String) row[1]);
            }
        }
        return known;
    }

    private static String key(String title) {
        return title.trim().toLowerCase(Locale.ROOT);
    }

    private static double dollars(PlaidClient.Transaction t) {
        return cents(t).doubleValue();
    }

    private static BigDecimal cents(PlaidClient.Transaction t) {
        return t.amount().setScale(2, RoundingMode.HALF_UP);
    }

    private boolean enabled() {
        return plaid.isConfigured() && cipher.isConfigured();
    }

    private void requireEnabled() {
        if (!enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Connecting a bank isn't set up on this server.");
        }
    }

    private BankConnection requireOwned(Long id, UserModel user) {
        return connections.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> ApiException.notFound("Bank connection not found"));
    }

    private UserModel requireUser(String email) {
        return users.findByEmailIgnoreCase(email).orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
    }

    private List<ConnectionView> views(UserModel user) {
        return connections.findByUserIdOrderById(user.getId()).stream()
                .map(c -> new ConnectionView(c.getId(), c.getInstitutionName(), c.isNeedsLogin(), c.getLastSyncedAt())).toList();
    }

    private void removeQuietly(String accessToken) {
        try {
            plaid.removeItem(accessToken);
        } catch (PlaidException e) {
            log.warn("Could not remove a Plaid item: {}", e.getCode());
        }
    }

    private static <R> R call(java.util.function.Supplier<R> request) {
        try {
            return request.get();
        } catch (PlaidException e) {
            throw unavailable(e);
        }
    }

    private static ApiException unavailable(PlaidException e) {
        log.warn("Plaid request failed: {}", e.getCode());
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "The bank connection service isn't responding. Please try again.");
    }
}

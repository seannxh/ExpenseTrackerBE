package com.springboot.api.expensetracker.bank;

import com.springboot.api.expensetracker.dto.ExpenseResponse;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.EntryKind;
import com.springboot.api.expensetracker.model.ExpenseModel;
import com.springboot.api.expensetracker.model.Money;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.ExpenseRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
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
 * Connects banks through Plaid. Settled purchases become expenses, store refunds become refunds and pay becomes income.
 *
 * <p>Pending purchases wait until they settle: their amount can still change (tips, holds) and the settled version
 * arrives as a new transaction.
 */
@Service
public class BankService {

    private static final Logger log = LoggerFactory.getLogger(BankService.class);
    private static final Duration FRESH = Duration.ofMinutes(15);
    private static final Duration BALANCES_FRESH = Duration.ofMinutes(5);
    private static final int MAX_CONNECTIONS = 5;
    private static final int MAX_RESTARTS = 3;
    private static final int MAX_PAGES = 100;
    /** A receipt scanned on the day can settle a few days later. */
    private static final int MATCH_DAYS = 4;

    public record ConnectionView(Long id, String name, boolean needsLogin, Instant lastSyncedAt, Instant balancesAt) {
    }

    public record Status(boolean enabled, List<ConnectionView> connections) {
    }

    /** @param preparing the bank is still gathering history; ask again shortly */
    public record SyncResult(List<ExpenseResponse> added, int removed, boolean preparing, List<ConnectionView> connections) {
    }

    private record Changes(List<PlaidClient.Transaction> added, List<PlaidClient.Transaction> modified, List<String> removed,
                           String cursor) {
    }

    private final PlaidClient plaid;
    private final TokenCipher cipher;
    private final BankConnectionRepository connections;
    private final ExpenseRepository expenses;
    private final UserRepository users;
    private final TransactionTemplate tx;

    public BankService(PlaidClient plaid, TokenCipher cipher, BankConnectionRepository connections,
                       ExpenseRepository expenses, UserRepository users, TransactionTemplate tx) {
        this.plaid = plaid;
        this.cipher = cipher;
        this.connections = connections;
        this.expenses = expenses;
        this.users = users;
        this.tx = tx;
    }

    public Status status(String email) {
        return new Status(enabled(), views(requireUser(email)));
    }

    public String linkToken(Long connectionId, String email) {
        return linkToken(connectionId, false, email);
    }

    public String linkToken(Long connectionId, boolean investments, String email) {
        requireEnabled();
        UserModel user = requireUser(email);
        if (connectionId != null) {
            BankConnection owned = requireOwned(connectionId, user);
            return call(() -> plaid.createLinkToken(user.getId(), cipher.decrypt(owned.getEncryptedAccessToken())));
        }
        if (connections.findByUserIdOrderById(user.getId()).size() >= MAX_CONNECTIONS) {
            throw ApiException.conflict("You can connect up to " + MAX_CONNECTIONS + " banks.");
        }
        return call(() -> plaid.createLinkToken(user.getId(), null, investments));
    }

    public Status connect(String publicToken, String institutionId, String institutionName, String email) {
        return connect(publicToken, institutionId, institutionName, false, email);
    }

    public Status connect(String publicToken, String institutionId, String institutionName, boolean investments,
                          String email) {
        requireEnabled();
        UserModel user = requireUser(email);
        List<BankConnection> mine = connections.findByUserIdOrderById(user.getId()).stream()
                .filter(c -> c.isInvestments() == investments).toList();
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
        c.setPurpose(investments ? "INVESTMENTS" : null);
        connections.save(c);
        return status(email);
    }

    /** @param force also read banks that were checked in the last few minutes */
    public SyncResult sync(boolean force, String email) {
        requireEnabled();
        UserModel user = requireUser(email);
        List<ExpenseResponse> added = new ArrayList<>();
        int removed = 0;
        boolean preparing = false;
        for (BankConnection c : connections.findByUserIdOrderById(user.getId())) {
            boolean fresh = c.getLastSyncedAt() != null && c.getLastSyncedAt().isAfter(Instant.now().minus(FRESH));
            if (c.isInvestments() || (!force && (fresh || c.isNeedsLogin()))) {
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
                Integer gone = tx.execute(s -> apply(c.getId(), c.getSyncCursor(), changes, user, added));
                removed += gone == null ? 0 : gone;
                log.info("Bank sync connection={} added={} removed={}", c.getId(), added.size() - before, gone);
            } catch (PlaidException e) {
                // One bank failing must not hide purchases from the others.
                log.warn("Bank sync connection={} failed: {}", c.getId(), e.getCode());
                if ("ITEM_LOGIN_REQUIRED".equals(e.getCode())) {
                    connections.askForLogin(c.getId());
                }
            }
        }
        return new SyncResult(added, removed, preparing, views(user));
    }

    /** An account's balance, with the name of the bank or brokerage it is at. */
    public record AccountBalance(String institution, PlaidClient.Account account) {
    }

    /**
     * Balances of every account across the user's logins. A login that fails is skipped, not fatal. One that needs the
     * user to sign in again is still tried, so it picks up by itself once they have.
     *
     * @param force also read logins whose balances were read in the last few minutes
     */
    public List<AccountBalance> balances(Long userId, boolean force) {
        if (!enabled()) {
            return List.of();
        }
        List<AccountBalance> out = new ArrayList<>();
        for (BankConnection c : connections.findByUserIdOrderById(userId)) {
            boolean fresh = c.getBalancesAt() != null && c.getBalancesAt().isAfter(Instant.now().minus(BALANCES_FRESH));
            if (fresh && !force) {
                continue;
            }
            try {
                plaid.accounts(cipher.decrypt(c.getEncryptedAccessToken()))
                        .forEach(a -> out.add(new AccountBalance(c.getInstitutionName(), a)));
                connections.balancesRead(c.getId(), Instant.now());
            } catch (PlaidException e) {
                log.warn("Balance read connection={} failed: {}", c.getId(), e.getCode());
                if ("ITEM_LOGIN_REQUIRED".equals(e.getCode())) {
                    connections.askForLogin(c.getId());
                }
            }
        }
        return out;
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

    private int apply(Long connectionId, String readFrom, Changes changes, UserModel user, List<ExpenseResponse> out) {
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
        }
        for (PlaidClient.Transaction t : changes.modified()) {
            expenses.findByUserAndBankTransactionId(user, t.id())
                    .filter(e -> e.getBankConnectionId() != null)
                    .ifPresent(e -> { // title and category may be the user's own wording by now
                        e.setAmount(dollars(t));
                        e.setKind(kindOf(t));
                        e.setDate(t.date());
                    });
        }
        List<PlaidClient.Transaction> purchases = changes.added().stream()
                .filter(t -> !t.pending()
                        && (BankCategories.isSpending(t) || BankCategories.isRefund(t) || BankCategories.isIncome(t)))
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
                EntryKind kind = kindOf(t);
                Optional<ExpenseModel> same = manual.stream()
                        .filter(e -> e.getKind() == kind)
                        .filter(e -> e.getAmount() != null && e.getAmount().compareTo(dollars(t)) == 0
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
                e.setCategory(kind == EntryKind.INCOME ? BankCategories.incomeCategoryOf(t)
                        : known.getOrDefault(key(t.title()), BankCategories.categoryOf(t)));
                e.setKind(kind);
                e.setBankTransactionId(t.id());
                e.setBankConnectionId(c.getId());
                fresh.add(e);
            }
            expenses.saveAll(fresh).forEach(e -> out.add(ExpenseResponse.from(e)));
        }
        c.setSyncCursor(changes.cursor());
        c.setLastSyncedAt(Instant.now());
        c.setNeedsLogin(false);
        return removed;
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

    /** Always positive. Whether the money went out or came back is the row's kind. */
    private static BigDecimal dollars(PlaidClient.Transaction t) {
        return Money.of(t.amount().abs());
    }

    private static EntryKind kindOf(PlaidClient.Transaction t) {
        if (BankCategories.isIncome(t)) {
            return EntryKind.INCOME;
        }
        return t.amount().signum() < 0 ? EntryKind.REFUND : EntryKind.EXPENSE;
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
                .map(c -> new ConnectionView(c.getId(), c.getInstitutionName(), c.isNeedsLogin(), c.getLastSyncedAt(),
                        c.getBalancesAt())).toList();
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

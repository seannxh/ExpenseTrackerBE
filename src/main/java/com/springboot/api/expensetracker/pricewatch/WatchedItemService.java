package com.springboot.api.expensetracker.pricewatch;

import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.ExpenseModel;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.ExpenseRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Items the user wants watched for a price drop. Prices come from the user for now ("I saw it for $X"); an automatic
 * price source can call {@link #recordPrice} the same way once one is connected.
 */
@Service
@Transactional
public class WatchedItemService {

    private final WatchedItemRepository items;
    private final ExpenseRepository expenses;
    private final UserRepository users;

    public WatchedItemService(WatchedItemRepository items, ExpenseRepository expenses, UserRepository users) {
        this.items = items;
        this.expenses = expenses;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<WatchedItemResponse> list(String email, LocalDate today) {
        return items.findByUserIdOrderByPurchasedOnDescIdDesc(user(email).getId()).stream()
                .map(item -> toResponse(item, today)).toList();
    }

    public WatchedItemResponse watch(WatchItemRequest request, String email, LocalDate today) {
        UserModel user = user(email);
        WatchedItem item = new WatchedItem();
        item.setUser(user);
        item.setCreatedAt(Instant.now());

        ExpenseModel expense = null;
        if (request.expenseId() != null) {
            expense = expenses.findByIdAndUser(request.expenseId(), user)
                    .orElseThrow(() -> ApiException.notFound("Expense not found"));
            if (expense.isRefund()) {
                throw ApiException.badRequest("A refund can't be watched for a price drop");
            }
            item.setExpenseId(expense.getId());
        }
        item.setName(firstText(request.name(), expense == null ? null : expense.getTitle(), "Name is required"));
        item.setStore(firstText(request.store(), expense == null ? null : expense.getTitle(), "Store is required"));
        item.setPricePaid(money(request.pricePaid() != null ? request.pricePaid()
                : expense == null || expense.getAmount() == null ? null : BigDecimal.valueOf(expense.getAmount()),
                "Price paid is required"));
        LocalDate purchasedOn = request.purchasedOn() != null ? request.purchasedOn()
                : expense == null ? null : expense.getDate();
        if (purchasedOn == null) {
            throw ApiException.badRequest("Purchase date is required");
        }
        if (purchasedOn.isAfter(today)) {
            throw ApiException.badRequest("Purchase date can't be in the future");
        }
        item.setPurchasedOn(purchasedOn);

        StoreRules.Rule rule = StoreRules.forStore(item.getStore()).orElse(null);
        LocalDate returnBy = request.returnBy() != null ? request.returnBy()
                : rule == null ? null : purchasedOn.plusDays(rule.returnDays());
        if (returnBy != null && returnBy.isBefore(purchasedOn)) {
            throw ApiException.badRequest("Return date can't be before the purchase date");
        }
        item.setReturnBy(returnBy);
        item.setPriceAdjustBy(rule == null ? null : rule.priceAdjustBy(purchasedOn, returnBy));
        return toResponse(items.save(item), today);
    }

    /** Keeps the lowest price seen; a higher price changes nothing. */
    public WatchedItemResponse recordPrice(Long id, SeenPriceRequest request, String email, LocalDate today) {
        WatchedItem item = owned(id, email);
        BigDecimal price = money(request.price(), "Price is required");
        if (item.getLowestSeenPrice() == null || price.compareTo(item.getLowestSeenPrice()) < 0) {
            item.setLowestSeenPrice(price);
            item.setLowestSeenAt(Instant.now());
        }
        return toResponse(item, today);
    }

    public void stopWatching(Long id, String email) {
        items.delete(owned(id, email));
    }

    static WatchedItemResponse toResponse(WatchedItem item, LocalDate today) {
        String how;
        LocalDate claimBy;
        if (item.getPriceAdjustBy() != null && !today.isAfter(item.getPriceAdjustBy())) {
            how = "PRICE_ADJUST";
            claimBy = item.getPriceAdjustBy();
        } else if (item.getReturnBy() != null && !today.isAfter(item.getReturnBy())) {
            how = "RETURN";
            claimBy = item.getReturnBy();
        } else {
            how = "CLOSED";
            claimBy = null;
        }
        BigDecimal savings = item.getLowestSeenPrice() == null ? BigDecimal.ZERO
                : item.getPricePaid().subtract(item.getLowestSeenPrice()).max(BigDecimal.ZERO);
        return new WatchedItemResponse(item.getId(), item.getExpenseId(), item.getName(), item.getStore(),
                item.getPricePaid(), item.getPurchasedOn(), item.getReturnBy(), item.getPriceAdjustBy(),
                item.getLowestSeenPrice(), claimBy, how, savings, savings.signum() > 0 && claimBy != null);
    }

    private WatchedItem owned(Long id, String email) {
        return items.findByIdAndUserId(id, user(email).getId())
                .orElseThrow(() -> ApiException.notFound("Watched item not found"));
    }

    private UserModel user(String email) {
        return users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
    }

    private static String firstText(String given, String fallback, String missingMessage) {
        String value = given != null && !given.isBlank() ? given : fallback;
        if (value == null || value.isBlank()) {
            throw ApiException.badRequest(missingMessage);
        }
        return value.trim();
    }

    private static BigDecimal money(BigDecimal value, String missingMessage) {
        if (value == null || value.signum() <= 0) {
            throw ApiException.badRequest(missingMessage);
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}

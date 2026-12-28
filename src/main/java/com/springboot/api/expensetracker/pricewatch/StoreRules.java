package com.springboot.api.expensetracker.pricewatch;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Default refund rules for stores we know. They only prefill dates the user can change: holiday windows and member
 * tiers often run longer, and product types (like phones) shorter. Sources and caveats are in the price-drop plan.
 */
public final class StoreRules {

    /**
     * @param returnDays           days after purchase the store takes most items back
     * @param priceAdjustDays      days after purchase the store refunds a drop in its own price; 0 when it doesn't
     * @param adjustsUntilReturnBy the store refunds a drop for as long as it takes the item back
     */
    public record Rule(String store, String key, int returnDays, int priceAdjustDays, boolean adjustsUntilReturnBy) {

        /** The last day the store refunds a drop, given the return date in use, or null when it never does. */
        LocalDate priceAdjustBy(LocalDate purchasedOn, LocalDate returnBy) {
            if (adjustsUntilReturnBy) {
                return returnBy;
            }
            return priceAdjustDays > 0 ? purchasedOn.plusDays(priceAdjustDays) : null;
        }
    }

    // Amazon and Walmart don't refund a drop, but returning and buying again works inside the return window.
    private static final List<Rule> RULES = List.of(
            new Rule("Target", "target", 30, 14, false),
            new Rule("Best Buy", "bestbuy", 15, 0, true),
            new Rule("Amazon", "amazon", 30, 0, false),
            new Rule("Walmart", "walmart", 90, 0, false));

    private StoreRules() {
    }

    /** Matches "Target", "TARGET T-1234", "Best Buy #512" or "bestbuy.com", but not "Targeted Media". */
    public static Optional<Rule> forStore(String store) {
        if (store == null) {
            return Optional.empty();
        }
        String[] words = store.toLowerCase(Locale.ROOT).replaceAll("[^a-z]+", " ").trim().split(" ");
        return RULES.stream().filter(rule -> startsWith(words, rule.key())).findFirst();
    }

    /** True when the first one or two words, joined, are the key, so "best buy" and "bestbuy" both match. */
    private static boolean startsWith(String[] words, String key) {
        return words[0].equals(key) || (words.length > 1 && (words[0] + words[1]).equals(key));
    }
}

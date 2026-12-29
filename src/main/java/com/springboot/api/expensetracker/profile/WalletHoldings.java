package com.springboot.api.expensetracker.profile;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.model.Money;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** A wallet's holdings with today's dollar value, kept on the asset as JSON. Coins with no price are left out. */
final class WalletHoldings {

    public record Priced(String coinId, String symbol, String network, BigDecimal amount, BigDecimal usd) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private WalletHoldings() {
    }

    /** Prices each holding and drops any without a price, so an unknown or spam coin can't inflate net worth. */
    static List<Priced> price(List<WalletService.Holding> held, Map<String, BigDecimal> usd) {
        return held.stream().filter(h -> usd.get(h.coinId()) != null)
                .map(h -> new Priced(h.coinId(), h.symbol(), h.network(), h.amount(), Money.of(usd.get(h.coinId()).multiply(h.amount()))))
                .sorted(Comparator.comparing(Priced::usd).reversed()).toList();
    }

    static BigDecimal total(List<Priced> priced) {
        return Money.of(priced.stream().map(Priced::usd).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    static String write(List<Priced> priced) {
        try {
            return JSON.writeValueAsString(priced);
        } catch (Exception e) {
            return "[]";
        }
    }

    static List<Priced> read(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return JSON.readValue(json, new TypeReference<List<Priced>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    static List<WalletService.Holding> asHoldings(String json) {
        return read(json).stream().map(p -> new WalletService.Holding(p.coinId(), p.symbol(), p.network(), p.amount())).toList();
    }
}

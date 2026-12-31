package com.springboot.api.expensetracker.profile;

import tools.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Live coin prices in US dollars from CoinGecko's free public API, which needs no key. Prices are cached for a
 * minute and searches for ten, so many users opening their net worth stay well under the free rate limit. An
 * optional free "demo" key (COINGECKO_API_KEY) raises that limit.
 */
@Service
public class CryptoPriceService {

    public record Coin(String id, String name, String symbol, String thumb) {
    }

    static final Duration PRICE_TTL = Duration.ofMinutes(1);
    static final Duration SEARCH_TTL = Duration.ofMinutes(10);

    private record Cached<T>(T value, Instant at) {
    }

    private final RestTemplate http;
    private final String baseUrl;
    private final String apiKey;
    private final Clock clock = Clock.systemUTC();
    private final Map<String, Cached<BigDecimal>> prices = new ConcurrentHashMap<>();
    private final Map<String, Cached<List<Coin>>> searches = new ConcurrentHashMap<>();

    public CryptoPriceService(RestTemplateBuilder builder,
                              @Value("${app.crypto.coingecko.base-url:https://api.coingecko.com/api/v3}") String baseUrl,
                              @Value("${app.crypto.coingecko.api-key:}") String apiKey) {
        this.http = builder.connectTimeout(Duration.ofSeconds(5)).readTimeout(Duration.ofSeconds(10)).build();
        this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
        this.apiKey = apiKey.trim();
    }

    /** USD price per coin id. Coins CoinGecko can't price (or can't be reached for) are left out. */
    public Map<String, BigDecimal> usd(Collection<String> coinIds) {
        Instant now = Instant.now(clock);
        Map<String, BigDecimal> out = new HashMap<>();
        List<String> missing = new ArrayList<>();
        for (String id : new LinkedHashSet<>(coinIds)) {
            Cached<BigDecimal> c = prices.get(id);
            if (c != null && c.at().plus(PRICE_TTL).isAfter(now)) out.put(id, c.value());
            else missing.add(id);
        }
        if (!missing.isEmpty()) {
            JsonNode body = get(UriComponentsBuilder.fromUriString(baseUrl + "/simple/price")
                    .queryParam("ids", String.join(",", missing)).queryParam("vs_currencies", "usd"));
            for (String id : missing) {
                JsonNode p = body == null ? null : body.path(id).path("usd");
                if (p != null && p.isNumber()) {
                    BigDecimal price = p.decimalValue();
                    prices.put(id, new Cached<>(price, now));
                    out.put(id, price);
                } else if (prices.containsKey(id)) {
                    out.put(id, prices.get(id).value()); // last known price beats none
                }
            }
        }
        return out;
    }

    /** Coins matching what the person typed, best matches first, at most eight. */
    public List<Coin> search(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (q.length() < 2 || q.length() > 40) return List.of();
        Instant now = Instant.now(clock);
        Cached<List<Coin>> c = searches.get(q);
        if (c != null && c.at().plus(SEARCH_TTL).isAfter(now)) return c.value();
        JsonNode body = get(UriComponentsBuilder.fromUriString(baseUrl + "/search").queryParam("query", q));
        List<Coin> coins = new ArrayList<>();
        if (body != null) {
            for (JsonNode n : body.path("coins")) {
                if (coins.size() == 8) break;
                coins.add(new Coin(n.path("id").asString(""), n.path("name").asString(""), n.path("symbol").asString("").toUpperCase(Locale.ROOT),
                        n.path("thumb").asString("").startsWith("https://") ? n.path("thumb").asString("") : null));
            }
            searches.put(q, new Cached<>(coins, now));
        }
        return coins;
    }

    private JsonNode get(UriComponentsBuilder uri) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.ACCEPT, "application/json");
        if (!apiKey.isEmpty()) headers.set("x-cg-demo-api-key", apiKey);
        try {
            return http.exchange(uri.encode().toUriString(), HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class).getBody();
        } catch (RestClientException e) {
            return null; // rate limited or down: callers fall back to cached or saved values
        }
    }
}

package com.springboot.api.expensetracker.bank;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The five Plaid calls we use. Nothing here logs a request, because requests carry credentials. */
@Component
public class PlaidClient {

    public record Exchange(String accessToken, String itemId) {
    }

    /** {@code amount} is positive when money left the account. */
    public record Transaction(String id, boolean pending, LocalDate date, BigDecimal amount, String title,
                              String primary, String detailed) {
    }

    public record Page(List<Transaction> added, List<Transaction> modified, List<String> removed, String nextCursor,
                       boolean hasMore) {
    }

    private final RestTemplate http;
    private final ObjectMapper json;
    private final String clientId;
    private final String secret;
    private final String baseUrl;

    public PlaidClient(RestTemplateBuilder builder, ObjectMapper json,
                       @Value("${app.bank.plaid.client-id:}") String clientId,
                       @Value("${app.bank.plaid.secret:}") String secret,
                       @Value("${app.bank.plaid.base-url:https://sandbox.plaid.com}") String baseUrl) {
        this.http = builder.connectTimeout(Duration.ofSeconds(5)).readTimeout(Duration.ofSeconds(30)).build();
        this.json = json;
        this.clientId = clientId.trim();
        this.secret = secret.trim();
        this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
    }

    public boolean isConfigured() {
        return !clientId.isEmpty() && !secret.isEmpty();
    }

    /** One account in a login, with Plaid's last known balance. */
    public record Account(String id, String name, String mask, String type, String subtype, BigDecimal current) {
    }

    public String createLinkToken(Long userId, String accessToken) {
        return createLinkToken(userId, accessToken, false);
    }

    /**
     * @param accessToken null for a new login; otherwise the login that needs repairing
     * @param investments link a 401k, IRA or brokerage (Plaid Investments) instead of a bank's transactions
     */
    public String createLinkToken(Long userId, String accessToken, boolean investments) {
        Map<String, Object> body = new HashMap<>(Map.of(
                "client_name", "Ledgerly", "language", "en", "country_codes", List.of("US"),
                "user", Map.of("client_user_id", String.valueOf(userId))));
        if (accessToken == null && investments) {
            body.put("products", List.of("investments"));
        } else if (accessToken == null) {
            body.put("products", List.of("transactions"));
            body.put("transactions", Map.of("days_requested", 90));
        } else {
            body.put("access_token", accessToken);
        }
        return post("/link/token/create", body).path("link_token").asString("");
    }

    public Exchange exchange(String publicToken) {
        JsonNode r = post("/item/public_token/exchange", Map.of("public_token", publicToken));
        return new Exchange(r.path("access_token").asString(""), r.path("item_id").asString(""));
    }

    public Page sync(String accessToken, String cursor) {
        Map<String, Object> body = new HashMap<>(Map.of("access_token", accessToken, "count", 500));
        if (cursor != null) {
            body.put("cursor", cursor);
        }
        JsonNode r = post("/transactions/sync", body);
        List<String> removed = new ArrayList<>();
        r.path("removed").forEach(n -> removed.add(n.path("transaction_id").asString("")));
        return new Page(transactions(r.path("added")), transactions(r.path("modified")), removed,
                r.path("next_cursor").asString(""), r.path("has_more").asBoolean(false));
    }

    /** Every account in the login with its cached balance (/accounts/get, which costs nothing extra). */
    public List<Account> accounts(String accessToken) {
        JsonNode r = post("/accounts/get", Map.of("access_token", accessToken));
        // Cached balances can still come back after the bank stops sharing new ones. The item says so.
        String problem = r.path("item").path("error").path("error_code").asString("");
        if ("ITEM_LOGIN_REQUIRED".equals(problem)) {
            throw new PlaidException(problem);
        }
        List<Account> out = new ArrayList<>();
        for (JsonNode a : r.path("accounts")) {
            JsonNode current = a.path("balances").path("current");
            out.add(new Account(a.path("account_id").asString(""), a.path("name").asString(""), a.path("mask").asString(""),
                    a.path("type").asString(""), a.path("subtype").asString(""),
                    current.isNumber() ? current.decimalValue() : null));
        }
        return out;
    }

    public void removeItem(String accessToken) {
        post("/item/remove", Map.of("access_token", accessToken));
    }

    private static List<Transaction> transactions(JsonNode list) {
        List<Transaction> out = new ArrayList<>();
        for (JsonNode n : list) {
            JsonNode category = n.path("personal_finance_category");
            // The authorized date is when the user paid; the posted date can be days later.
            String date = n.hasNonNull("authorized_date") ? n.path("authorized_date").asString("") : n.path("date").asString("");
            String title = n.hasNonNull("merchant_name") ? n.path("merchant_name").asString("") : n.path("name").asString("");
            out.add(new Transaction(n.path("transaction_id").asString(""), n.path("pending").asBoolean(false), LocalDate.parse(date),
                    n.path("amount").decimalValue(), title, category.path("primary").asString(""), category.path("detailed").asString("")));
        }
        return out;
    }

    private JsonNode post(String path, Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("PLAID-CLIENT-ID", clientId);
        headers.set("PLAID-SECRET", secret);
        try {
            JsonNode response = http.postForObject(baseUrl + path, new HttpEntity<>(body, headers), JsonNode.class);
            if (response == null) {
                throw new PlaidException("UNAVAILABLE");
            }
            return response;
        } catch (HttpStatusCodeException e) {
            throw new PlaidException(errorCode(e.getResponseBodyAsString()));
        } catch (RestClientException e) {
            throw new PlaidException("UNAVAILABLE");
        }
    }

    private String errorCode(String body) {
        try {
            return json.readTree(body).path("error_code").asString("UNAVAILABLE");
        } catch (Exception e) {
            return "UNAVAILABLE";
        }
    }
}

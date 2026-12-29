package com.springboot.api.expensetracker.profile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.model.Money;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.util.Optional;

/**
 * RentCast's value estimate (AVM). The key comes from RENTCAST_API_KEY and is only ever sent in the request header,
 * never logged.
 */
@Component
public class RentCastValuationClient implements HomeValuationClient {

    private final RestTemplate http;
    private final ObjectMapper json;
    private final String apiKey;
    private final String baseUrl;

    public RentCastValuationClient(RestTemplateBuilder builder, ObjectMapper json,
                                   @Value("${app.valuation.rentcast.api-key:}") String apiKey,
                                   @Value("${app.valuation.rentcast.base-url:https://api.rentcast.io/v1}") String baseUrl) {
        this.http = builder.setConnectTimeout(Duration.ofSeconds(5)).setReadTimeout(Duration.ofSeconds(20)).build();
        this.json = json;
        this.apiKey = apiKey.trim();
        this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
    }

    @Override
    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    @Override
    public Optional<Estimate> estimate(Property p) {
        String url = valueUrl(baseUrl, p);
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Api-Key", apiKey);
        headers.set(HttpHeaders.ACCEPT, "application/json");
        try {
            String body = http.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class).getBody();
            JsonNode root = json.readTree(body == null ? "{}" : body);
            if (!root.path("price").isNumber()) {
                return Optional.empty();
            }
            return Optional.of(new Estimate(Money.of(root.get("price").decimalValue()),
                    decimalOrNull(root, "priceRangeLow"), decimalOrNull(root, "priceRangeHigh"),
                    root.path("subjectProperty").path("formattedAddress").asText(null)));
        } catch (HttpClientErrorException e) {
            int code = e.getStatusCode().value();
            if (code == 404 || code == 400) {
                return Optional.empty(); // RentCast couldn't match the address
            }
            if (code == 401 || code == 403) {
                throw new LookupFailed(LookupFailed.Reason.KEY_REJECTED, "RentCast returned " + code);
            }
            if (code == 429) {
                throw new LookupFailed(LookupFailed.Reason.LIMIT_REACHED, "RentCast returned 429");
            }
            throw new LookupFailed(LookupFailed.Reason.UNAVAILABLE, "RentCast returned " + code);
        } catch (org.springframework.web.client.RestClientException | java.io.IOException e) {
            throw new LookupFailed(LookupFailed.Reason.UNAVAILABLE, "RentCast didn't answer");
        }
    }

    /**
     * The lookup address. Only what the owner filled in is sent: a wrong home type (say, a house when it's a condo)
     * moves the estimate more than leaving it out, so RentCast picks the type itself when none is set.
     */
    static String valueUrl(String baseUrl, Property p) {
        UriComponentsBuilder uri = UriComponentsBuilder.fromHttpUrl(baseUrl + "/avm/value")
                .queryParam("address", p.address());
        if (p.homeType() != null) uri.queryParam("propertyType", p.homeType().label());
        if (p.bedrooms() != null) uri.queryParam("bedrooms", p.bedrooms());
        if (p.bathrooms() != null) uri.queryParam("bathrooms", p.bathrooms());
        if (p.squareFeet() != null) uri.queryParam("squareFootage", p.squareFeet());
        return uri.encode().toUriString();
    }

    private static java.math.BigDecimal decimalOrNull(JsonNode root, String field) {
        return root.path(field).isNumber() ? Money.of(root.get(field).decimalValue()) : null;
    }
}

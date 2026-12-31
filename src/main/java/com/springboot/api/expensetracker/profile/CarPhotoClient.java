package com.springboot.api.expensetracker.profile;

import tools.jackson.databind.JsonNode;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.util.Optional;

/**
 * Finds a photo of a car on Wikimedia Commons, which is free, needs no key and allows reuse of its images.
 * It matches the model and year well; the color only when someone has uploaded that color.
 */
@Component
public class CarPhotoClient {

    private final RestTemplate http;

    public CarPhotoClient(RestTemplateBuilder builder) {
        this.http = builder.connectTimeout(Duration.ofSeconds(5)).readTimeout(Duration.ofSeconds(10)).build();
    }

    /** An https link to an 800px-wide photo, or empty when nothing matches. */
    public Optional<String> find(String query) {
        String url = UriComponentsBuilder.fromUriString("https://commons.wikimedia.org/w/api.php")
                .queryParam("action", "query").queryParam("format", "json").queryParam("generator", "search")
                .queryParam("gsrsearch", "filetype:bitmap " + query).queryParam("gsrnamespace", 6)
                .queryParam("gsrlimit", 1).queryParam("prop", "imageinfo").queryParam("iiprop", "url")
                .queryParam("iiurlwidth", 800).encode().toUriString();
        HttpHeaders headers = new HttpHeaders();
        // Wikimedia asks every client to name itself.
        headers.set(HttpHeaders.USER_AGENT, "LedgerlyApp/1.0 (expense tracker)");
        try {
            JsonNode pages = http.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class)
                    .getBody().path("query").path("pages");
            for (JsonNode page : pages) {
                String thumb = page.path("imageinfo").path(0).path("thumburl").asString("");
                if (thumb.startsWith("https://") && thumb.length() <= 255) {
                    return Optional.of(thumb);
                }
            }
            return Optional.empty();
        } catch (RestClientException | NullPointerException e) {
            return Optional.empty();
        }
    }
}

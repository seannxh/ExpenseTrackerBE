package com.springboot.api.expensetracker.profile;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Home values, car photos and crypto while the other site is slow to answer. The database has two connections here,
 * so if a waiting lookup held one, nobody else's page would load.
 */
@SpringBootTest(properties = {"spring.datasource.hikari.maximum-pool-size=2", "spring.datasource.hikari.connection-timeout=2000"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SlowLookupsIntegrationTest {

    private static final String WALLET = "0x52908400098527886E0F7030069857D2E4169EE7";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean HomeValuationClient valuations;
    @MockitoBean CarPhotoClient photos;
    @MockitoBean CryptoPriceService prices;
    @MockitoBean WalletService wallets;

    private final ExecutorService people = Executors.newCachedThreadPool();
    private final Semaphore asked = new Semaphore(0);
    private final Semaphore answers = new Semaphore(0);
    private volatile boolean slow;

    private <T> Answer<T> slowly(T answer) {
        return call -> {
            if (slow) {
                asked.release();
                assertTrue(answers.tryAcquire(20, TimeUnit.SECONDS));
            }
            return answer;
        };
    }

    @BeforeEach
    void scriptTheOtherSites() {
        when(valuations.isConfigured()).thenReturn(true);
        when(valuations.estimate(any())).thenAnswer(slowly(Optional.of(new HomeValuationClient.Estimate(
                new BigDecimal("350000"), new BigDecimal("330000"), new BigDecimal("370000"), "1 Main St"))));
        when(photos.find(anyString())).thenAnswer(slowly(Optional.of("https://example.com/car.jpg")));
        when(prices.usd(anyCollection())).thenReturn(Map.of("ethereum", new BigDecimal("3000")));
        when(wallets.read(any(), anyString())).thenAnswer(slowly(Optional.of(List.of(
                new WalletService.Holding("ethereum", "ETH", "Ethereum", new BigDecimal("2"))))));
    }

    @AfterEach
    void stop() {
        answers.release(100);
        people.shutdownNow();
    }

    private String signUp() throws Exception {
        String body = json.writeValueAsString(Map.of("name", "Slow Site", "email", "l" + UUID.randomUUID() + "@example.com", "password", "Password1"));
        return "Bearer " + mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getCookie("session").getValue();
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String who, Object body) throws Exception {
        request.header("Authorization", who);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private Future<MockHttpServletResponse> later(MockHttpServletRequestBuilder request, String who, Object body) {
        return people.submit(() -> send(request, who, body));
    }

    private JsonNode read(MockHttpServletResponse r) throws Exception {
        assertTrue(r.getStatus() < 300, "answered " + r.getStatus() + ": " + r.getContentAsString());
        return json.readTree(r.getContentAsString());
    }

    private long add(String who, Map<String, Object> asset) throws Exception {
        return read(send(post("/api/assets"), who, asset)).get("id").asLong();
    }

    private void waitForLookups(int n) throws InterruptedException {
        assertTrue(asked.tryAcquire(n, 10, TimeUnit.SECONDS), n + " lookups should be waiting on the other site");
    }

    private static Map<String, Object> home() {
        return Map.of("type", "HOME", "name", "House", "value", "320000", "address", "1 Main St, Houston, TX 77002");
    }

    private static Map<String, Object> car(String name) {
        return Map.of("type", "VEHICLE", "name", name, "value", "20000");
    }

    private static Map<String, Object> wallet(String name) {
        return Map.of("type", "CRYPTO", "name", name, "value", "0", "walletChain", "EVM", "walletAddress", WALLET);
    }

    @Test
    void everySlowLookupLeavesTheDatabaseFree() throws Exception {
        String reader = signUp();
        String owner = signUp();
        String collector = signUp();
        long home = add(owner, home());
        long car = add(owner, car("Roadster"));
        long wallet = add(collector, wallet("Cold wallet"));

        slow = true;
        List<Future<MockHttpServletResponse>> waiting = new ArrayList<>(List.of(
                later(post("/api/assets/" + home + "/revalue"), owner, null),
                later(post("/api/assets/" + car + "/photo"), owner, null),
                later(post("/api/assets"), owner, wallet("New wallet")),
                later(put("/api/assets/" + wallet), collector, wallet("Renamed wallet")),
                later(post("/api/assets/crypto/refresh"), collector, null)));
        waitForLookups(waiting.size());

        assertEquals(0, read(send(get("/api/assets"), reader, null)).get("assets").size()); // everyone else carries on
        assertEquals(2, read(send(get("/api/assets"), owner, null)).get("assets").size());

        answers.release(waiting.size());
        for (Future<MockHttpServletResponse> w : waiting) {
            read(w.get(10, TimeUnit.SECONDS));
        }
        assertEquals(3, read(send(get("/api/assets"), owner, null)).get("assets").size());
    }

    @Test
    void anEditMadeDuringALookupIsKept() throws Exception {
        String me = signUp();
        long car = add(me, car("Old name"));
        long wallet = add(me, wallet("Old label"));
        slow = true;
        var photo = later(post("/api/assets/" + car + "/photo"), me, null);
        var refresh = later(post("/api/assets/crypto/refresh"), me, null);
        waitForLookups(2);
        slow = false; // the edits below don't wait
        read(send(put("/api/assets/" + car), me, car("New name")));
        read(send(put("/api/assets/" + wallet), me, wallet("New label")));
        answers.release(2);

        JsonNode pictured = read(photo.get(10, TimeUnit.SECONDS));
        assertEquals("New name", pictured.get("name").asString());
        assertEquals("https://example.com/car.jpg", pictured.get("imageUrl").asString());
        assertTrue(read(refresh.get(10, TimeUnit.SECONDS)).toString().contains("New label"));
        String saved = read(send(get("/api/assets"), me, null)).toString();
        assertTrue(saved.contains("New name") && saved.contains("New label"));
    }

    @Test
    void anAssetDeletedDuringALookupStaysDeleted() throws Exception {
        String me = signUp();
        long home = add(me, home());
        slow = true;
        var value = later(post("/api/assets/" + home + "/revalue"), me, null);
        waitForLookups(1);
        assertEquals(204, send(delete("/api/assets/" + home), me, null).getStatus());
        answers.release();
        assertEquals(404, value.get(10, TimeUnit.SECONDS).getStatus());
        assertEquals(0, read(send(get("/api/assets"), me, null)).get("assets").size());
    }
}

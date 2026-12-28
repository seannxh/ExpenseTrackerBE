package com.springboot.api.expensetracker.pricewatch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Watching purchases for a price drop, through the real security chain and H2. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PriceWatchIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired WatchedItemRepository items;

    private String signUp() throws Exception {
        String body = json.writeValueAsString(Map.of("name", "Tester", "email", "w" + UUID.randomUUID() + "@example.com", "password", "Password1"));
        String r = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(r).get("token").asText();
    }

    private ResultActions send(String bearer, MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private static String daysAgo(int days) {
        return LocalDate.now().minusDays(days).toString();
    }

    @Test
    void anExpenseCanBeWatchedAndADropInsideTheWindowIsClaimable() throws Exception {
        String me = signUp();
        long expenseId = body(send(me, post("/api/expenses/create"),
                Map.of("title", "Target", "amount", 199.99, "category", "Shopping", "date", daysAgo(3)))
                .andExpect(status().isCreated())).get("id").asLong();

        JsonNode watched = body(send(me, post("/api/watched-items"), Map.of("expenseId", expenseId, "name", "AirPods Pro"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.store").value("Target"))
                .andExpect(jsonPath("$.pricePaid").value(199.99))
                .andExpect(jsonPath("$.priceAdjustBy").value(LocalDate.now().plusDays(11).toString()))
                .andExpect(jsonPath("$.claimHow").value("PRICE_ADJUST"))
                .andExpect(jsonPath("$.claimable").value(false)));
        long id = watched.get("id").asLong();

        send(me, post("/api/watched-items/" + id + "/price"), Map.of("price", 149.99))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.savings").value(50.0))
                .andExpect(jsonPath("$.claimable").value(true));
        // A higher price later doesn't hide the drop.
        send(me, post("/api/watched-items/" + id + "/price"), Map.of("price", 189))
                .andExpect(jsonPath("$.lowestSeenPrice").value(149.99));

        mvc.perform(get("/api/watched-items").header("Authorization", me))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].name").value("AirPods Pro"));
        mvc.perform(delete("/api/watched-items/" + id).header("Authorization", me)).andExpect(status().isNoContent());
        mvc.perform(get("/api/watched-items").header("Authorization", me)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void storesWithoutPriceAdjustmentFallBackToReturningAndOldPurchasesAreClosed() throws Exception {
        String me = signUp();
        send(me, post("/api/watched-items"), Map.of("name", "Blender", "store", "Walmart", "pricePaid", 80, "purchasedOn", daysAgo(10)))
                .andExpect(jsonPath("$.priceAdjustBy").value(nullValue()))
                .andExpect(jsonPath("$.claimHow").value("RETURN"))
                .andExpect(jsonPath("$.claimBy").value(LocalDate.now().plusDays(80).toString()));
        // Unknown store and no return date: nothing to claim against, so the user is told it's closed.
        send(me, post("/api/watched-items"), Map.of("name", "Lamp", "store", "Corner Shop", "pricePaid", 40, "purchasedOn", daysAgo(1)))
                .andExpect(jsonPath("$.returnBy").value(nullValue()))
                .andExpect(jsonPath("$.claimHow").value("CLOSED"));
        // A return date the user gives wins over the guess, and Best Buy matches prices until then.
        send(me, post("/api/watched-items"), Map.of("name", "TV", "store", "Best Buy #512", "pricePaid", 500,
                        "purchasedOn", daysAgo(20), "returnBy", LocalDate.now().plusDays(5).toString()))
                .andExpect(jsonPath("$.priceAdjustBy").value(LocalDate.now().plusDays(5).toString()))
                .andExpect(jsonPath("$.claimHow").value("PRICE_ADJUST"));
        send(me, post("/api/watched-items"), Map.of("name", "Old TV", "store", "Best Buy", "pricePaid", 500, "purchasedOn", daysAgo(60)))
                .andExpect(jsonPath("$.claimHow").value("CLOSED"));
    }

    @Test
    void badInputIsRejected() throws Exception {
        String me = signUp();
        send(me, post("/api/watched-items"), Map.of("name", "Thing", "store", "Target", "pricePaid", 10))
                .andExpect(status().isBadRequest());
        send(me, post("/api/watched-items"), Map.of("name", "Thing", "store", "Target", "pricePaid", -1, "purchasedOn", daysAgo(1)))
                .andExpect(status().isBadRequest());
        send(me, post("/api/watched-items"), Map.of("name", "Thing", "store", "Target", "pricePaid", 10,
                "purchasedOn", LocalDate.now().plusDays(3).toString())).andExpect(status().isBadRequest());
        send(me, post("/api/watched-items"), Map.of("name", "Thing", "store", "Target", "pricePaid", 10,
                "purchasedOn", daysAgo(2), "returnBy", daysAgo(5))).andExpect(status().isBadRequest());
        long refundId = body(send(me, post("/api/expenses/create"),
                Map.of("title", "Target", "amount", 20, "category", "Shopping", "date", daysAgo(1), "kind", "REFUND"))).get("id").asLong();
        send(me, post("/api/watched-items"), Map.of("expenseId", refundId)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/watched-items").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void itemsArePrivateAndGoAwayWithTheAccount() throws Exception {
        String me = signUp();
        String other = signUp();
        long otherExpense = body(send(other, post("/api/expenses/create"),
                Map.of("title", "Amazon", "amount", 30, "category", "Shopping", "date", daysAgo(1)))).get("id").asLong();
        send(me, post("/api/watched-items"), Map.of("expenseId", otherExpense)).andExpect(status().isNotFound());

        long mine = body(send(me, post("/api/watched-items"),
                Map.of("name", "Headphones", "store", "Amazon", "pricePaid", 200, "purchasedOn", daysAgo(1)))).get("id").asLong();
        send(other, post("/api/watched-items/" + mine + "/price"), Map.of("price", 1)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/watched-items/" + mine).header("Authorization", other)).andExpect(status().isNotFound());
        mvc.perform(get("/api/watched-items").header("Authorization", other)).andExpect(jsonPath("$.length()").value(0));

        mvc.perform(delete("/api/auth/delete").header("Authorization", me)).andExpect(status().isOk());
        assertTrue(items.findById(mine).isEmpty());
    }
}

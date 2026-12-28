package com.springboot.api.expensetracker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The Transactions screen asks for one page at a time, with filters, sorting and totals done by the server. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransactionsPagingIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    private String bearer;

    @BeforeEach
    void signUpAndAddRows() throws Exception {
        String body = json.writeValueAsString(Map.of("name", "Pages", "email", "p" + UUID.randomUUID() + "@example.com", "password", "Password1"));
        bearer = "Bearer " + mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("session").getValue();
        add("Coffee", "4.50", "Dining Out", "2026-05-01", "EXPENSE");
        add("Groceries run", "62.10", "Groceries", "2026-05-02", "EXPENSE");
        add("Movie", "15.00", "Entertainment", "2026-05-03", "EXPENSE");
        add("Groceries refund", "10.10", "Groceries", "2026-05-04", "REFUND");
        add("Paycheck", "2000.00", "Paycheck", "2026-05-05", "INCOME");
        add("Lunch", "15.00", "Dining Out", "2026-05-06", "EXPENSE");
        add("Old coffee", "3.00", "Dining Out", "2026-04-20", "EXPENSE");
    }

    private void add(String title, String amount, String category, String date, String kind) throws Exception {
        String body = "{\"title\":\"" + title + "\",\"amount\":" + amount + ",\"category\":\"" + category
                + "\",\"date\":\"" + date + "\",\"kind\":\"" + kind + "\"}";
        mvc.perform(post("/api/expenses/create").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    private JsonNode getJson(String path, String... params) throws Exception {
        var request = get(path).header("Authorization", bearer);
        for (int i = 0; i < params.length; i += 2) request = request.param(params[i], params[i + 1]);
        return json.readTree(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static List<String> titles(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.get("content").forEach(e -> out.add(e.get("title").asText()));
        return out;
    }

    @Test
    void pagesComeNewestFirstAndSayWhenTheyEnd() throws Exception {
        JsonNode first = getJson("/api/expenses/myexpense", "page", "0", "size", "3");
        assertEquals(List.of("Lunch", "Paycheck", "Groceries refund"), titles(first));
        assertEquals(7, first.get("totalElements").asInt());
        assertEquals(3, first.get("totalPages").asInt());
        assertFalse(first.get("last").asBoolean());

        JsonNode third = getJson("/api/expenses/myexpense", "page", "2", "size", "3");
        assertEquals(List.of("Old coffee"), titles(third));
        assertTrue(third.get("last").asBoolean());
    }

    @Test
    void filtersByCategoryIgnoringCase() throws Exception {
        JsonNode page = getJson("/api/expenses/myexpense", "page", "0", "size", "20", "category", "dining out");
        assertEquals(List.of("Lunch", "Coffee", "Old coffee"), titles(page));
    }

    @Test
    void sortsByAmountWithNewestFirstOnTies() throws Exception {
        JsonNode high = getJson("/api/expenses/myexpense", "page", "0", "size", "4", "sort", "amount_desc");
        assertEquals(List.of("Paycheck", "Groceries run", "Lunch", "Movie"), titles(high), "Lunch and Movie are both 15.00");
        JsonNode low = getJson("/api/expenses/myexpense", "page", "0", "size", "2", "sort", "amount_asc");
        assertEquals(List.of("Old coffee", "Coffee"), titles(low));
    }

    @Test
    void totalsCoverEveryMatchNotJustOnePage() throws Exception {
        JsonNode all = getJson("/api/expenses/myexpense/totals");
        assertEquals(7, all.get("count").asInt());
        // 4.50 + 62.10 + 15.00 - 10.10 + 15.00 + 3.00; the paycheck is income, not spending.
        assertEquals(0, new BigDecimal("89.50").compareTo(all.get("netSpent").decimalValue()), all.toString());
        assertEquals(0, new BigDecimal("2000.00").compareTo(all.get("income").decimalValue()));

        JsonNode groceries = getJson("/api/expenses/myexpense/totals", "category", "Groceries");
        assertEquals(2, groceries.get("count").asInt());
        assertEquals(0, new BigDecimal("52.00").compareTo(groceries.get("netSpent").decimalValue()));

        JsonNode may = getJson("/api/expenses/myexpense/totals", "startDate", "2026-05-01", "endDate", "2026-05-31", "search", "coffee");
        assertEquals(1, may.get("count").asInt());
        assertEquals(0, new BigDecimal("4.50").compareTo(may.get("netSpent").decimalValue()));

        JsonNode none = getJson("/api/expenses/myexpense/totals", "search", "nothing like this");
        assertEquals(0, none.get("count").asInt());
        assertEquals(0, BigDecimal.ZERO.compareTo(none.get("netSpent").decimalValue()));
    }

    @Test
    void exportUsesTheSameCategoryFilter() throws Exception {
        String csv = mvc.perform(get("/api/expenses/export").header("Authorization", bearer).param("category", "Entertainment"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(csv.contains("Movie"));
        assertFalse(csv.contains("Coffee"));
    }

    @Test
    void anotherUsersRowsNeverCountTowardTheTotals() throws Exception {
        String mine = bearer;
        signUpAndAddRows(); // a second account with the same rows
        bearer = mine;
        assertEquals(7, getJson("/api/expenses/myexpense/totals").get("count").asInt());
    }
}

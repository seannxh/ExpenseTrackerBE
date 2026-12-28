package com.springboot.api.expensetracker;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.model.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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

/**
 * Money is stored and added as exact cents, end to end. Uses its own H2 database: the 1000-row import would otherwise
 * run into ids handed out before another test class recreated the shared test schema.
 */
@SpringBootTest(properties =
        "spring.datasource.url=jdbc:h2:mem:exactmoney;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ExactMoneyIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    private String bearer;

    @BeforeEach
    void signUp() throws Exception {
        String body = json.writeValueAsString(Map.of("name", "Cents", "email", "c" + UUID.randomUUID() + "@example.com", "password", "Password1"));
        String r = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        bearer = "Bearer " + json.readTree(r).get("token").asText();
    }

    private String create(String amount) throws Exception {
        String body = "{\"title\":\"Gum\",\"amount\":" + amount + ",\"category\":\"Groceries\",\"date\":\"2026-03-10\"}";
        return mvc.perform(post("/api/expenses/create").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void theAmountColumnIsDecimalTwelveTwo() {
        Map<String, Object> column = jdbc.queryForMap("SELECT DATA_TYPE, NUMERIC_PRECISION, NUMERIC_SCALE "
                + "FROM INFORMATION_SCHEMA.COLUMNS WHERE UPPER(TABLE_NAME) = 'EXPENSE_MODEL' AND UPPER(COLUMN_NAME) = 'AMOUNT'");
        String type = String.valueOf(column.get("DATA_TYPE")).toUpperCase();
        assertTrue(type.contains("DEC") || type.contains("NUMERIC"), "an exact decimal type, not DOUBLE: " + column);
        assertEquals(12, ((Number) column.get("NUMERIC_PRECISION")).intValue());
        assertEquals(2, ((Number) column.get("NUMERIC_SCALE")).intValue());
    }

    @Test
    void amountsComeBackAsExactCents() throws Exception {
        assertTrue(create("12.345").contains("\"amount\":12.35"), "rounded half up to cents");
        assertTrue(create("19.99").contains("\"amount\":19.99"));
        assertTrue(create("7").contains("\"amount\":7.00"), "always two places");
    }

    @Test
    void tenDimesAddUpToExactlyOneDollar() throws Exception {
        for (int i = 0; i < 10; i++) create("0.1");
        String dashboard = mvc.perform(get("/api/expenses/dashboard").header("Authorization", bearer)
                        .param("startDate", "2026-03-01").param("endDate", "2026-03-31"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        // With doubles this sum is 0.9999999999999999 before rounding.
        assertTrue(dashboard.contains("\"totalSpent\":1.00"), dashboard);
        assertTrue(dashboard.contains("\"averagePerExpense\":0.10"), dashboard);
    }

    @Test
    void aThousandPenniesImportAsExactlyTenDollars() throws Exception {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            rows.add(Map.of("title", "Penny " + i, "amount", 0.01, "category", "Other", "date", "2026-04-02"));
        }
        mvc.perform(post("/api/expenses/import").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("expenses", rows)))).andExpect(status().isOk());
        String summary = mvc.perform(get("/api/expenses/summary-by-category").header("Authorization", bearer)
                        .param("startDate", "2026-04-01").param("endDate", "2026-04-30"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(0, new BigDecimal("10.00").compareTo(json.readTree(summary).get(0).get("total").decimalValue()), summary);
    }

    @Test
    void moneyHelperTurnsDoublesIntoTheCentsTheyShow() {
        assertEquals(new BigDecimal("19.99"), Money.of(19.99));
        assertEquals(new BigDecimal("2.68"), Money.of(2.675), "uses the text 2.675, not the double just below it");
        assertEquals(new BigDecimal("0.30"), Money.of(0.1 + 0.2));
        assertEquals(25.0, Money.percent(new BigDecimal("25.00"), new BigDecimal("100.00")));
        assertEquals(0.0, Money.percent(Money.ZERO, Money.ZERO));
    }
}

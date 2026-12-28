package com.springboot.api.expensetracker.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.model.ExpenseModel;
import com.springboot.api.expensetracker.service.ExpenseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ExpenseToolsTest {

    private static final String EMAIL = "test@example.com";

    @Mock
    private ExpenseService expenseService;

    private final ObjectMapper mapper = new ObjectMapper();
    private ExpenseTools tools;

    @BeforeEach
    void setup() {
        tools = new ExpenseTools(expenseService, mapper);
    }

    private static ExpenseModel expense(long id, String title, double amount, String category, String date) {
        ExpenseModel e = new ExpenseModel();
        e.setId(id);
        e.setTitle(title);
        e.setAmount(amount);
        e.setCategory(category);
        e.setDate(Date.from(LocalDate.parse(date).atStartOfDay(ZoneId.systemDefault()).toInstant()));
        return e;
    }

    private JsonNode json(ExpenseTools.ToolResult r) throws Exception {
        return mapper.readTree(r.content);
    }

    @Test
    void definitions_listThreeTools() {
        List<Map<String, Object>> defs = tools.definitions();
        assertEquals(3, defs.size());
        assertTrue(defs.toString().contains("draft_expense"));
    }

    @Test
    void getExpenses_filtersByDateAndCategory_newestFirst() throws Exception {
        when(expenseService.getUserExpenses(EMAIL)).thenReturn(List.of(
                expense(1, "Old groceries", 50, "Groceries", "2026-11-01"),
                expense(2, "HEB", 40, "Groceries", "2026-12-05"),
                expense(3, "Movie", 15, "Entertainment", "2026-12-06"),
                expense(4, "Costco", 120, "Groceries", "2026-12-20")));

        JsonNode out = json(tools.execute("get_expenses",
                "{\"start_date\":\"2026-12-01\",\"end_date\":\"2026-12-31\",\"category\":\"groceries\"}", EMAIL));

        assertEquals(2, out.get("total_matching").asInt());
        assertEquals("Costco", out.get("expenses").get(0).get("title").asText());
        assertEquals("HEB", out.get("expenses").get(1).get("title").asText());
    }

    @Test
    void getSpendingSummary_totalsByCategory() throws Exception {
        when(expenseService.getUserExpenses(EMAIL)).thenReturn(List.of(
                expense(1, "HEB", 40.10, "Groceries", "2026-12-05"),
                expense(2, "Costco", 59.90, "Groceries", "2026-12-20"),
                expense(3, "Movie", 15, "Entertainment", "2026-12-06")));

        JsonNode out = json(tools.execute("get_spending_summary", "{}", EMAIL));

        assertEquals(115.0, out.get("total_spent").asDouble(), 0.001);
        assertEquals("Groceries", out.get("by_category").get(0).get("category").asText());
        assertEquals(100.0, out.get("by_category").get(0).get("total").asDouble(), 0.001);
    }

    @Test
    void draftExpense_returnsDraft_andDoesNotSave() throws Exception {
        ExpenseTools.ToolResult r = tools.execute("draft_expense",
                "{\"title\":\"Chipotle lunch\",\"amount\":12.5,\"category\":\"dining out\",\"date\":\"2026-12-20\"}", EMAIL);

        assertNotNull(r.draftExpense);
        assertEquals("Dining Out", r.draftExpense.get("category"));
        assertEquals(12.5, r.draftExpense.get("amount"));
        assertEquals("2026-12-20", r.draftExpense.get("date"));
        assertEquals("awaiting_user_confirmation", json(r).get("status").asText());
        verify(expenseService, never()).createExpense(any(), anyString());
    }

    @Test
    void draftExpense_rejectsBadInput_withReadableError() throws Exception {
        ExpenseTools.ToolResult negative = tools.execute("draft_expense",
                "{\"title\":\"Refund\",\"amount\":-5,\"category\":\"Food\"}", EMAIL);
        assertNull(negative.draftExpense);
        assertTrue(json(negative).get("error").asText().contains("amount"));

        ExpenseTools.ToolResult badCategory = tools.execute("draft_expense",
                "{\"title\":\"Thing\",\"amount\":5,\"category\":\"Lottery\"}", EMAIL);
        assertNull(badCategory.draftExpense);
        assertTrue(json(badCategory).get("error").asText().contains("Invalid category"));
    }

    @Test
    void badDate_andUnknownTool_returnErrors() throws Exception {
        assertTrue(json(tools.execute("get_expenses", "{\"start_date\":\"12/01/2026\"}", EMAIL))
                .get("error").asText().contains("YYYY-MM-DD"));
        assertTrue(json(tools.execute("delete_everything", "{}", EMAIL))
                .get("error").asText().contains("Unknown tool"));
    }
}

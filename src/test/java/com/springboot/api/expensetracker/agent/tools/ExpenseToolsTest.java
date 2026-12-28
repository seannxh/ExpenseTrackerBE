package com.springboot.api.expensetracker.agent.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.dto.CategoryTotal;
import com.springboot.api.expensetracker.dto.ExpenseFilter;
import com.springboot.api.expensetracker.dto.ExpenseResponse;
import com.springboot.api.expensetracker.service.ExpenseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ExpenseToolsTest {

    private static final String EMAIL = "test@example.com";
    private static final ToolContext CONTEXT = new ToolContext(EMAIL);
    private static final Clock FIXED_CLOCK = Clock.fixed(
            LocalDate.of(2026, 12, 27).atStartOfDay(ZoneId.of("UTC")).toInstant(), ZoneId.of("UTC"));

    private final ObjectMapper json = new ObjectMapper();
    private ExpenseService expenseService;
    private ToolRegistry registry;

    @BeforeEach
    void setUp() {
        expenseService = mock(ExpenseService.class);
        registry = new ToolRegistry(List.of(
                new GetExpensesTool(expenseService, json),
                new GetSpendingSummaryTool(expenseService, json),
                new DraftExpenseTool(json, FIXED_CLOCK)), json);
    }

    private JsonNode run(String tool, String args) throws Exception {
        return json.readTree(registry.execute(tool, args, CONTEXT).content());
    }

    private static ExpenseResponse expense(long id, String title, double amount, String category, String date) {
        return new ExpenseResponse(id, title, amount, category, LocalDate.parse(date));
    }

    // ---------- registry ----------

    @Test
    void registry_exposesAllThreeToolDefinitions() {
        assertEquals(3, registry.definitions().size());
        String defs = registry.definitions().toString();
        assertTrue(defs.contains("get_expenses") && defs.contains("get_spending_summary") && defs.contains("draft_expense"));
    }

    @Test
    void registry_turnsUnknownToolsAndBadJsonIntoErrors() throws Exception {
        assertTrue(run("delete_everything", "{}").get("error").asText().contains("Unknown tool"));
        assertTrue(run("get_expenses", "{not json").get("error").asText().contains("not valid JSON"));
        assertTrue(run("get_expenses", "[1,2]").get("error").asText().contains("JSON object"));
    }

    @Test
    void registry_rejectsDuplicateToolNames() {
        GetExpensesTool tool = new GetExpensesTool(expenseService, json);
        assertThrows(IllegalStateException.class, () -> new ToolRegistry(List.of(tool, tool), json));
    }

    // ---------- get_expenses ----------

    @Test
    void getExpenses_passesDateRangeAndAuthenticatedUser_thenFiltersCategory() throws Exception {
        when(expenseService.getUserExpenses(any(), eq(EMAIL))).thenReturn(List.of(
                expense(3, "Costco", 120, "Groceries", "2026-12-20"),
                expense(2, "Movie", 15, "Entertainment", "2026-12-06"),
                expense(1, "HEB", 40, "Groceries", "2026-12-05")));

        JsonNode out = run("get_expenses",
                "{\"start_date\":\"2026-12-01\",\"end_date\":\"2026-12-31\",\"category\":\"groceries\",\"limit\":1}");

        ArgumentCaptor<ExpenseFilter> filter = ArgumentCaptor.forClass(ExpenseFilter.class);
        verify(expenseService).getUserExpenses(filter.capture(), eq(EMAIL));
        assertEquals(LocalDate.of(2026, 12, 1), filter.getValue().startDate());
        assertEquals(LocalDate.of(2026, 12, 31), filter.getValue().endDate());
        assertEquals(2, out.get("total_matching").asInt());
        assertEquals(1, out.get("returned").asInt());
        assertEquals("Costco", out.get("expenses").get(0).get("title").asText());
    }

    @Test
    void getExpenses_rejectsBadDatesAndReversedRanges() throws Exception {
        assertTrue(run("get_expenses", "{\"start_date\":\"12/01/2026\"}").get("error").asText().contains("YYYY-MM-DD"));
        assertTrue(run("get_expenses", "{\"start_date\":\"2026-12-31\",\"end_date\":\"2026-12-01\"}")
                .get("error").asText().contains("on or before"));
        verifyNoInteractions(expenseService);
    }

    // ---------- get_spending_summary ----------

    @Test
    void spendingSummary_sortsCategoriesAndTotals() throws Exception {
        when(expenseService.summaryByCategory(null, null, EMAIL)).thenReturn(List.of(
                new CategoryTotal("Entertainment", 15.0),
                new CategoryTotal("Groceries", 100.1)));

        JsonNode out = run("get_spending_summary", "{}");

        assertEquals(115.1, out.get("total_spent").asDouble(), 0.001);
        assertEquals("Groceries", out.get("by_category").get(0).get("category").asText());
    }

    // ---------- draft_expense ----------

    @Test
    void draftExpense_normalizesAndReturnsDraft_withoutTouchingTheDatabase() {
        ToolResult result = registry.execute("draft_expense",
                "{\"title\":\" Chipotle lunch \",\"amount\":12.499,\"category\":\"dining out\"}", CONTEXT);

        assertNotNull(result.draft());
        assertEquals("Chipotle lunch", result.draft().title());
        assertEquals(12.5, result.draft().amount());
        assertEquals("Dining Out", result.draft().category());
        assertEquals(LocalDate.of(2026, 12, 27), result.draft().date()); // defaults to "today"
        assertTrue(result.content().contains("awaiting_user_confirmation"));
        verifyNoInteractions(expenseService);
    }

    @Test
    void draftExpense_rejectsInvalidInput_withMessagesTheModelCanActOn() throws Exception {
        assertTrue(run("draft_expense", "{\"title\":\"x\",\"amount\":0,\"category\":\"Food\"}").get("error").asText().contains("amount"));
        assertTrue(run("draft_expense", "{\"title\":\"x\",\"amount\":\"12\",\"category\":\"Food\"}").get("error").asText().contains("number"));
        assertTrue(run("draft_expense", "{\"title\":\"x\",\"amount\":5,\"category\":\"Lottery\"}").get("error").asText().contains("Invalid category"));
        assertTrue(run("draft_expense", "{\"amount\":5,\"category\":\"Food\"}").get("error").asText().contains("title"));
        assertTrue(run("draft_expense", "{\"title\":\"x\",\"amount\":5,\"category\":\"Food\",\"date\":\"2027-03-01\"}")
                .get("error").asText().contains("future"));
        assertNull(registry.execute("draft_expense", "{\"title\":\"x\",\"amount\":0,\"category\":\"Food\"}", CONTEXT).draft());
    }
}

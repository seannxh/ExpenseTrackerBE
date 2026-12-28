package com.springboot.api.expensetracker.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.model.ExpenseModel;
import com.springboot.api.expensetracker.service.ExpenseService;
import com.springboot.api.expensetracker.service.ExpenseServiceImplement;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * The "menu" of actions the AI agent can ask for.
 *
 * The model never touches the database. It only picks a tool name and arguments;
 * this class runs the real code, always scoped to the logged-in user's email
 * (which comes from Spring Security, never from the model).
 */
@Component
public class ExpenseTools {

    static final String GET_EXPENSES = "get_expenses";
    static final String GET_SPENDING_SUMMARY = "get_spending_summary";
    static final String DRAFT_EXPENSE = "draft_expense";

    private static final int DEFAULT_LIMIT = 25;
    private static final int MAX_LIMIT = 100;
    private static final double MAX_AMOUNT = 100_000;

    private final ExpenseService expenseService;
    private final ObjectMapper mapper;

    public ExpenseTools(ExpenseService expenseService, ObjectMapper mapper) {
        this.expenseService = expenseService;
        this.mapper = mapper;
    }

    /**
     * Result of running one tool: the text sent back to the model, plus (for draft_expense)
     * the drafted expense the user still has to confirm. Nothing is saved by the agent.
     */
    public static class ToolResult {
        public final String content;
        public final Map<String, Object> draftExpense;

        ToolResult(String content, Map<String, Object> draftExpense) {
            this.content = content;
            this.draftExpense = draftExpense;
        }

        static ToolResult text(String content) {
            return new ToolResult(content, null);
        }
    }

    // ---------------------------------------------------------------------
    // Tool definitions (OpenAI function-calling format)
    // ---------------------------------------------------------------------

    public List<Map<String, Object>> definitions() {
        Map<String, Object> dateRange = new LinkedHashMap<>();
        dateRange.put("start_date", prop("string", "Inclusive start date, YYYY-MM-DD. Omit for no lower bound."));
        dateRange.put("end_date", prop("string", "Inclusive end date, YYYY-MM-DD. Omit for no upper bound."));

        Map<String, Object> getExpensesProps = new LinkedHashMap<>(dateRange);
        getExpensesProps.put("category", prop("string", "Only return this category, e.g. Groceries."));
        getExpensesProps.put("limit", prop("integer", "Max rows to return (default 25, max 100), newest first."));

        Map<String, Object> addProps = new LinkedHashMap<>();
        addProps.put("title", prop("string", "Short description, e.g. 'Chipotle lunch'."));
        addProps.put("amount", prop("number", "Amount in US dollars, greater than 0."));
        Map<String, Object> category = prop("string", "Spending category.");
        category.put("enum", ExpenseServiceImplement.ALLOWED_CATEGORIES);
        addProps.put("category", category);
        addProps.put("date", prop("string", "Date of the expense, YYYY-MM-DD. Defaults to today."));

        return List.of(
                function(GET_EXPENSES,
                        "List the user's individual expenses, optionally filtered by date range and category.",
                        getExpensesProps, List.of()),
                function(GET_SPENDING_SUMMARY,
                        "Get total spending and a per-category breakdown for a date range. Use this for 'how much did I spend' questions.",
                        dateRange, List.of()),
                function(DRAFT_EXPENSE,
                        "Prepare a new expense for the user to review. This does NOT save anything: the app shows the draft "
                                + "with Confirm and Cancel buttons, and it is only saved if the user taps Confirm. "
                                + "Only call this when the user clearly wants to add or log an expense.",
                        addProps, List.of("title", "amount", "category"))
        );
    }

    // ---------------------------------------------------------------------
    // Tool execution
    // ---------------------------------------------------------------------

    public ToolResult execute(String toolName, String argumentsJson, String userEmail) {
        try {
            JsonNode args = mapper.readTree(argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson);
            switch (toolName) {
                case GET_EXPENSES:
                    return ToolResult.text(getExpenses(args, userEmail));
                case GET_SPENDING_SUMMARY:
                    return ToolResult.text(getSpendingSummary(args, userEmail));
                case DRAFT_EXPENSE:
                    return draftExpense(args);
                default:
                    return ToolResult.text(error("Unknown tool: " + toolName));
            }
        } catch (IllegalArgumentException e) {
            // Bad input from the model: send the reason back so it can fix it or ask the user.
            return ToolResult.text(error(e.getMessage()));
        } catch (Exception e) {
            return ToolResult.text(error("Tool failed: " + e.getMessage()));
        }
    }

    private String getExpenses(JsonNode args, String email) throws Exception {
        LocalDate start = optionalDate(args, "start_date");
        LocalDate end = optionalDate(args, "end_date");
        String category = text(args, "category");
        int limit = Math.max(1, Math.min(args.path("limit").asInt(DEFAULT_LIMIT), MAX_LIMIT));

        List<ExpenseModel> matches = inRange(expenseService.getUserExpenses(email), start, end).stream()
                .filter(e -> category == null || category.equalsIgnoreCase(e.getCategory()))
                .sorted(Comparator.comparing(ExpenseTools::localDate, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());

        List<Map<String, Object>> rows = matches.stream().limit(limit).map(this::row).collect(Collectors.toList());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total_matching", matches.size());
        out.put("returned", rows.size());
        out.put("expenses", rows);
        return mapper.writeValueAsString(out);
    }

    private String getSpendingSummary(JsonNode args, String email) throws Exception {
        LocalDate start = optionalDate(args, "start_date");
        LocalDate end = optionalDate(args, "end_date");
        List<ExpenseModel> matches = inRange(expenseService.getUserExpenses(email), start, end);

        Map<String, Double> byCategory = new HashMap<>();
        for (ExpenseModel e : matches) {
            String cat = e.getCategory() == null ? "Other" : e.getCategory();
            byCategory.merge(cat, amount(e), Double::sum);
        }

        List<Map<String, Object>> breakdown = byCategory.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .map(en -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("category", en.getKey());
                    m.put("total", round(en.getValue()));
                    return m;
                })
                .collect(Collectors.toList());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("start_date", start == null ? null : start.toString());
        out.put("end_date", end == null ? null : end.toString());
        out.put("expense_count", matches.size());
        out.put("total_spent", round(matches.stream().mapToDouble(ExpenseTools::amount).sum()));
        out.put("by_category", breakdown);
        return mapper.writeValueAsString(out);
    }

    /** Validates and normalizes the expense, but does NOT save it: the user confirms in the UI. */
    private ToolResult draftExpense(JsonNode args) throws Exception {
        String title = text(args, "title");
        if (title == null) throw new IllegalArgumentException("title is required.");
        if (title.length() > 100) title = title.substring(0, 100);

        if (!args.path("amount").isNumber()) throw new IllegalArgumentException("amount must be a number.");
        double amount = args.path("amount").asDouble();
        if (amount <= 0 || amount > MAX_AMOUNT) {
            throw new IllegalArgumentException("amount must be greater than 0 and at most " + (int) MAX_AMOUNT + ".");
        }

        // Same rules the real create endpoint uses, so a confirmed draft always saves cleanly.
        String category = ExpenseServiceImplement.formatAndValidateCategory(text(args, "category"));

        LocalDate date = optionalDate(args, "date");
        if (date == null) date = LocalDate.now();
        if (date.isAfter(LocalDate.now().plusDays(1))) {
            throw new IllegalArgumentException("date can't be in the future.");
        }

        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("title", title);
        draft.put("amount", round(amount));
        draft.put("category", category);
        draft.put("date", date.toString());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "awaiting_user_confirmation");
        out.put("draft", draft);
        out.put("note", "Not saved yet. Ask the user to check it and tap Confirm to save, or Cancel.");
        return new ToolResult(mapper.writeValueAsString(out), draft);
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private static List<ExpenseModel> inRange(List<ExpenseModel> all, LocalDate start, LocalDate end) {
        if (start != null && end != null && start.isAfter(end)) {
            throw new IllegalArgumentException("start_date must be on or before end_date.");
        }
        return all.stream().filter(e -> {
            LocalDate d = localDate(e);
            if (d == null) return start == null && end == null;
            return (start == null || !d.isBefore(start)) && (end == null || !d.isAfter(end));
        }).collect(Collectors.toList());
    }

    private Map<String, Object> row(ExpenseModel e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("title", e.getTitle());
        m.put("amount", round(amount(e)));
        m.put("category", e.getCategory());
        LocalDate d = localDate(e);
        m.put("date", d == null ? null : d.toString());
        return m;
    }

    static LocalDate localDate(ExpenseModel e) {
        if (e.getDate() == null) return null;
        // java.sql.Date (what JPA returns) doesn't support toInstant(), so go through epoch millis.
        return new Date(e.getDate().getTime()).toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private static double amount(ExpenseModel e) {
        return e.getAmount() == null ? 0 : e.getAmount();
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static String text(JsonNode args, String field) {
        JsonNode n = args.get(field);
        if (n == null || n.isNull()) return null;
        String s = n.asText().trim();
        return s.isEmpty() ? null : s;
    }

    private static LocalDate optionalDate(JsonNode args, String field) {
        String s = text(args, field);
        if (s == null) return null;
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(field + " must be in YYYY-MM-DD format, got '" + s + "'.");
        }
    }

    private String error(String message) {
        try {
            return mapper.writeValueAsString(Map.of("error", message));
        } catch (Exception e) {
            return "{\"error\":\"" + message.replace("\"", "'") + "\"}";
        }
    }

    private static Map<String, Object> prop(String type, String description) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", type);
        p.put("description", description);
        return p;
    }

    private static Map<String, Object> function(String name, String description,
                                                Map<String, Object> properties, List<String> required) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("type", "object");
        params.put("properties", properties);
        params.put("required", required);

        Map<String, Object> fn = new LinkedHashMap<>();
        fn.put("name", name);
        fn.put("description", description);
        fn.put("parameters", params);

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", fn);
        return tool;
    }
}

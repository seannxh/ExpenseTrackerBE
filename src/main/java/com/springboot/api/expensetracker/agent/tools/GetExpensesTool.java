package com.springboot.api.expensetracker.agent.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.dto.ExpenseFilter;
import com.springboot.api.expensetracker.dto.ExpenseResponse;
import com.springboot.api.expensetracker.model.EntryKind;
import com.springboot.api.expensetracker.service.ExpenseService;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lists the user's expenses, newest first, optionally filtered by date range and category. Read-only. */
@Component
public class GetExpensesTool implements AgentTool {

    static final String NAME = "get_expenses";
    static final int DEFAULT_LIMIT = 25;
    static final int MAX_LIMIT = 100;

    private final ExpenseService expenseService;
    private final ObjectMapper objectMapper;

    public GetExpensesTool(ExpenseService expenseService, ObjectMapper objectMapper) {
        this.expenseService = expenseService;
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Map<String, Object> definition() {
        Map<String, Object> props = ToolSchema.dateRangeProperties();
        props.put("category", ToolSchema.property("string", "Only include this category, e.g. Groceries."));
        props.put("limit", ToolSchema.property("integer", "Max rows to return, newest first (default 25, max 100)."));
        return ToolSchema.function(NAME,
                "List the user's individual expenses, optionally filtered by date range and category.",
                props, List.of());
    }

    @Override
    public ToolResult execute(JsonNode args, ToolContext context) throws Exception {
        LocalDate start = ToolArguments.optionalDate(args, "start_date");
        LocalDate end = ToolArguments.optionalDate(args, "end_date");
        ToolArguments.requireOrderedRange(start, end);
        String category = ToolArguments.optionalText(args, "category");
        int limit = ToolArguments.boundedInt(args, "limit", DEFAULT_LIMIT, 1, MAX_LIMIT);

        List<ExpenseResponse> matches = expenseService
                .getUserExpenses(new ExpenseFilter(start, end, "desc", null), context.userEmail())
                .stream()
                .filter(e -> category == null || category.equalsIgnoreCase(e.category()))
                .toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total_matching", matches.size());
        out.put("returned", Math.min(limit, matches.size()));
        out.put("expenses", matches.stream().limit(limit).map(GetExpensesTool::row).toList());
        return ToolResult.citing(objectMapper.writeValueAsString(out),
                matches.stream().limit(limit).map(ExpenseResponse::id).toList());
    }

    private static Map<String, Object> row(ExpenseResponse e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.id());
        m.put("title", e.title());
        m.put("amount", e.amount());
        m.put("type", switch (e.kind()) {
            case REFUND -> "refund (money back)";
            case INCOME -> "income (money received, not spending)";
            default -> "expense";
        });
        m.put("category", e.category());
        m.put("date", e.date() == null ? null : e.date().toString());
        return m;
    }
}

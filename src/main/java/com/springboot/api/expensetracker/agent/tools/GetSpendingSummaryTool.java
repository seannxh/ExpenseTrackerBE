package com.springboot.api.expensetracker.agent.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.dto.CategoryTotal;
import com.springboot.api.expensetracker.model.Money;
import com.springboot.api.expensetracker.service.ExpenseService;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Totals the user's spending per category for a date range (aggregated in the database). Read-only. */
@Component
public class GetSpendingSummaryTool implements AgentTool {

    static final String NAME = "get_spending_summary";

    private final ExpenseService expenseService;
    private final ObjectMapper objectMapper;

    public GetSpendingSummaryTool(ExpenseService expenseService, ObjectMapper objectMapper) {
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
        props.put("category", ToolSchema.property("string",
                "Only total this category, e.g. Dining Out. Set it whenever the question is about one category."));
        return ToolSchema.function(NAME,
                "Get total spending and a per-category breakdown for a date range. "
                        + "Prefer this for 'how much did I spend' questions.",
                props, List.of());
    }

    @Override
    public ToolResult execute(JsonNode args, ToolContext context) throws Exception {
        LocalDate start = ToolArguments.optionalDate(args, "start_date");
        LocalDate end = ToolArguments.optionalDate(args, "end_date");
        ToolArguments.requireOrderedRange(start, end);

        String category = ToolArguments.optionalText(args, "category");

        List<CategoryTotal> totals = expenseService.summaryByCategory(start, end, context.userEmail()).stream()
                .filter(t -> category == null || category.equalsIgnoreCase(t.category()))
                .sorted(Comparator.comparing(CategoryTotal::total).reversed())
                .toList();
        BigDecimal total = Money.sum(totals, CategoryTotal::total);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("start_date", start == null ? null : start.toString());
        out.put("end_date", end == null ? null : end.toString());
        out.put("total_spent", total);
        out.put("by_category", totals);
        return ToolResult.citing(objectMapper.writeValueAsString(out),
                expenseService.expenseIds(start, end, category, context.userEmail()));
    }
}

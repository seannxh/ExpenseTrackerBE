package com.springboot.api.expensetracker.agent.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.dto.ExpenseDraft;
import com.springboot.api.expensetracker.service.ExpenseServiceImplement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Prepares a new expense for the user to review. Deliberately has NO write access:
 * the draft is returned to the UI, and only the user's Confirm saves it (human in the loop).
 */
@Component
public class DraftExpenseTool implements AgentTool {

    static final String NAME = "draft_expense";
    static final int MAX_TITLE_LENGTH = 255;
    static final double MAX_AMOUNT = 1_000_000;

    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public DraftExpenseTool(ObjectMapper objectMapper) {
        this(objectMapper, Clock.systemDefaultZone());
    }

    /** Visible for testing with a fixed clock. */
    DraftExpenseTool(ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Map<String, Object> definition() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("title", ToolSchema.property("string", "Short description, e.g. 'Chipotle lunch'."));
        props.put("amount", ToolSchema.property("number", "Amount in US dollars, greater than 0."));
        Map<String, Object> category = ToolSchema.property("string", "Spending category.");
        category.put("enum", new TreeSet<>(ExpenseServiceImplement.ALLOWED_CATEGORIES));
        props.put("category", category);
        props.put("date", ToolSchema.property("string", "Date of the expense, YYYY-MM-DD. Defaults to today."));
        return ToolSchema.function(NAME,
                "Prepare a new expense for the user to review. This does NOT save anything: the app shows the "
                        + "draft with Confirm and Cancel buttons and only saves it if the user taps Confirm. "
                        + "Only call this when the user clearly wants to add or log an expense.",
                props, List.of("title", "amount", "category"));
    }

    @Override
    public ToolResult execute(JsonNode args, ToolContext context) throws Exception {
        String title = ToolArguments.requiredText(args, "title");
        if (title.length() > MAX_TITLE_LENGTH) {
            title = title.substring(0, MAX_TITLE_LENGTH);
        }

        JsonNode amountNode = args.get("amount");
        if (amountNode == null || !amountNode.isNumber()) {
            throw new IllegalArgumentException("amount must be a number.");
        }
        double amount = Math.round(amountNode.asDouble() * 100.0) / 100.0;
        if (amount < 0.01 || amount > MAX_AMOUNT) {
            throw new IllegalArgumentException("amount must be between 0.01 and " + (long) MAX_AMOUNT + ".");
        }

        // Same validation the create endpoint applies, so a confirmed draft always saves cleanly.
        String category;
        try {
            category = ExpenseServiceImplement.formatAndValidateCategory(ToolArguments.requiredText(args, "category"));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(e.getMessage());
        }

        LocalDate today = LocalDate.now(clock);
        LocalDate date = ToolArguments.optionalDate(args, "date");
        if (date == null) {
            date = today;
        } else if (date.isAfter(today.plusDays(1))) {
            throw new IllegalArgumentException("date can't be in the future.");
        }

        ExpenseDraft draft = new ExpenseDraft(title, amount, category, date);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "awaiting_user_confirmation");
        out.put("draft", Map.of("title", title, "amount", amount, "category", category, "date", date.toString()));
        out.put("note", "Not saved yet. Ask the user to review it and tap Confirm to save, or Cancel.");
        return new ToolResult(objectMapper.writeValueAsString(out), draft);
    }
}

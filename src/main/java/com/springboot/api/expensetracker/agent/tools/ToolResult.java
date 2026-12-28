package com.springboot.api.expensetracker.agent.tools;

import com.springboot.api.expensetracker.dto.ExpenseDraft;

import java.util.List;

/**
 * Outcome of one tool call.
 *
 * @param content JSON text sent back to the model as the tool message
 * @param draft   expense prepared for user confirmation (only set by draft_expense), else null
 * @param citedExpenseIds expenses this result was computed from, so the UI can point at them
 */
public record ToolResult(String content, ExpenseDraft draft, List<Long> citedExpenseIds) {

    public static ToolResult of(String content) {
        return new ToolResult(content, null, List.of());
    }

    public static ToolResult citing(String content, List<Long> expenseIds) {
        return new ToolResult(content, null, expenseIds);
    }
}

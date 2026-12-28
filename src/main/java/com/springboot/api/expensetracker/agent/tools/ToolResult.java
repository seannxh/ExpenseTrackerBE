package com.springboot.api.expensetracker.agent.tools;

import com.springboot.api.expensetracker.dto.ExpenseDraft;

/**
 * Outcome of one tool call.
 *
 * @param content JSON text sent back to the model as the tool message
 * @param draft   expense prepared for user confirmation (only set by draft_expense), else null
 */
public record ToolResult(String content, ExpenseDraft draft) {

    public static ToolResult of(String content) {
        return new ToolResult(content, null);
    }
}

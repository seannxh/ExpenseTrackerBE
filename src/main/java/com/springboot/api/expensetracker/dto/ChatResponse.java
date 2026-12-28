package com.springboot.api.expensetracker.dto;

/**
 * Response body of {@code POST /api/chat}.
 *
 * @param response       assistant text to show the user
 * @param pendingExpense expense the assistant drafted and the user must confirm, or null
 */
public record ChatResponse(String response, ExpenseDraft pendingExpense) {

    public static ChatResponse text(String response) {
        return new ChatResponse(response, null);
    }
}

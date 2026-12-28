package com.springboot.api.expensetracker.dto;

import java.util.List;

/**
 * Response body of {@code POST /api/chat}.
 *
 * @param response       assistant text to show the user
 * @param pendingExpense  the last drafted expense, or null. Kept for clients that only show one
 * @param pendingExpenses every expense the assistant drafted; each needs the user's confirmation
 * @param citedExpenseIds expenses the answer is based on; empty when there are none or too many to be useful
 */
public record ChatResponse(String response, ExpenseDraft pendingExpense, List<ExpenseDraft> pendingExpenses,
                           List<Long> citedExpenseIds) {

    public static ChatResponse of(String response, List<ExpenseDraft> drafts, List<Long> citedExpenseIds) {
        return new ChatResponse(response, drafts.isEmpty() ? null : drafts.get(drafts.size() - 1),
                List.copyOf(drafts), citedExpenseIds);
    }

    public static ChatResponse text(String response) {
        return of(response, List.of(), List.of());
    }
}

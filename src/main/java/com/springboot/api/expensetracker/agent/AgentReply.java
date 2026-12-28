package com.springboot.api.expensetracker.agent;

import java.util.Map;

/**
 * What the agent sends back: the answer text, plus an optional drafted expense.
 * A draft is never saved by the agent; the user confirms it in the chat box.
 */
public class AgentReply {
    private final String response;
    private final Map<String, Object> pendingExpense;

    public AgentReply(String response, Map<String, Object> pendingExpense) {
        this.response = response;
        this.pendingExpense = pendingExpense;
    }

    public String getResponse() {
        return response;
    }

    /** title, amount, category, date (YYYY-MM-DD), or null if nothing was drafted. */
    public Map<String, Object> getPendingExpense() {
        return pendingExpense;
    }
}

package com.springboot.api.expensetracker.agent.llm;

/**
 * A single tool invocation requested by the model.
 *
 * @param id            provider-assigned id, echoed back with the tool result
 * @param name          tool name, e.g. {@code get_spending_summary}
 * @param argumentsJson raw JSON arguments chosen by the model (untrusted input)
 */
public record ToolCall(String id, String name, String argumentsJson) {
}

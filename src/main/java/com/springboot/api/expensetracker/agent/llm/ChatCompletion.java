package com.springboot.api.expensetracker.agent.llm;

import java.util.List;
import java.util.Map;

/**
 * The model's reply for one turn: either final text, or one or more tool calls to run.
 *
 * @param content    assistant text (may be null when the model only requests tools)
 * @param toolCalls  tools the model wants executed, in order (empty when it is done)
 * @param rawMessage the assistant message exactly as returned, appended back into the conversation
 */
public record ChatCompletion(String content, List<ToolCall> toolCalls, Map<String, Object> rawMessage) {

    public ChatCompletion {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public boolean requestsTools() {
        return !toolCalls.isEmpty();
    }
}

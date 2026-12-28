package com.springboot.api.expensetracker.agent;

import java.util.List;
import java.util.Map;

/**
 * Thin wrapper around OpenAI's Chat Completions API.
 * Kept as an interface so the agent loop can be unit tested with a fake client.
 */
public interface OpenAiClient {

    /**
     * Sends the conversation plus the tool menu and returns the first "choice"
     * from the response: { "message": {...}, "finish_reason": "stop" | "tool_calls" }.
     */
    Map<String, Object> chat(List<Map<String, Object>> messages, List<Map<String, Object>> tools);
}

package com.springboot.api.expensetracker.agent.llm;

import java.util.List;
import java.util.Map;

/**
 * Port to a chat-completion LLM that supports tool calling.
 *
 * <p>The agent depends on this interface, not on OpenAI directly, so the loop can be unit tested
 * with a scripted fake and the provider can be swapped without touching agent logic.
 */
public interface ChatCompletionClient {

    /** False when no API key is configured; the agent then answers with a friendly "not configured" message. */
    boolean isConfigured();

    /**
     * Sends the conversation and the tool menu, returning the model's next message.
     *
     * @param userEmail who the call is for; its cost counts against their share of the daily AI budget
     * @param messages conversation so far, in OpenAI chat format (role/content/tool_calls/tool_call_id)
     * @param tools    tool definitions in OpenAI function-calling format
     * @throws LlmException when the provider rejects or fails the request, or today's AI budget is used up
     */
    ChatCompletion complete(String userEmail, List<Map<String, Object>> messages, List<Map<String, Object>> tools);
}

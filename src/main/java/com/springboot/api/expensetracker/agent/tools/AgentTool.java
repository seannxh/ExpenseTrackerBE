package com.springboot.api.expensetracker.agent.tools;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/**
 * One capability the agent may request. Implementations are Spring beans collected by {@link ToolRegistry}.
 *
 * <p>Contract: arguments come from the model and are untrusted. Implementations validate them and throw
 * {@link IllegalArgumentException} with a readable message on bad input; the registry returns that message
 * to the model so it can correct itself or ask the user. Tools always act for {@link ToolContext#userEmail()},
 * which comes from the authenticated request, never from the model.
 */
public interface AgentTool {

    /** Unique tool name the model calls, e.g. {@code get_expenses}. */
    String name();

    /** OpenAI function-calling definition: {@code {"type":"function","function":{...}}}. */
    Map<String, Object> definition();

    ToolResult execute(JsonNode arguments, ToolContext context) throws Exception;
}

package com.springboot.api.expensetracker.agent.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Collects every {@link AgentTool} bean, exposes their definitions to the model and dispatches calls.
 *
 * <p>Never throws: unknown tools, malformed JSON and validation failures become an {@code {"error": ...}}
 * tool result, so a confused model gets feedback instead of crashing the request.
 */
@Component
public class ToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(ToolRegistry.class);

    private final Map<String, AgentTool> toolsByName;
    private final ObjectMapper objectMapper;

    public ToolRegistry(List<AgentTool> tools, ObjectMapper objectMapper) {
        this.toolsByName = tools.stream()
                .collect(Collectors.toMap(AgentTool::name, Function.identity(), (a, b) -> {
                    throw new IllegalStateException("Duplicate agent tool name: " + a.name());
                }, LinkedHashMap::new));
        this.objectMapper = objectMapper;
    }

    public List<Map<String, Object>> definitions() {
        return toolsByName.values().stream().map(AgentTool::definition).toList();
    }

    public ToolResult execute(String name, String argumentsJson, ToolContext context) {
        AgentTool tool = toolsByName.get(name);
        if (tool == null) {
            return error("Unknown tool: " + name);
        }
        try {
            JsonNode args = objectMapper.readTree(argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson);
            if (!args.isObject()) {
                return error("Tool arguments must be a JSON object.");
            }
            return tool.execute(args, context);
        } catch (IllegalArgumentException e) {
            return error(e.getMessage());
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return error("Tool arguments were not valid JSON.");
        } catch (Exception e) {
            log.warn("Agent tool '{}' failed: {}", name, e.getClass().getSimpleName());
            return error("The " + name + " tool failed. Try again or ask the user to rephrase.");
        }
    }

    private ToolResult error(String message) {
        try {
            return ToolResult.of(objectMapper.writeValueAsString(Map.of("error", message)));
        } catch (Exception e) {
            return ToolResult.of("{\"error\":\"Tool error\"}");
        }
    }
}

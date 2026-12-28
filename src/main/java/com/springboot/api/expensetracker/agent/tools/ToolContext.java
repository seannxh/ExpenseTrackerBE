package com.springboot.api.expensetracker.agent.tools;

/** Per-request context passed to every tool. {@code userEmail} is taken from the verified JWT. */
public record ToolContext(String userEmail) {
}

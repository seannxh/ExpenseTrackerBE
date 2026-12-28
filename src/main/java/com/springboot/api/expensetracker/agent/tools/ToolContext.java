package com.springboot.api.expensetracker.agent.tools;

import java.time.LocalDate;

/**
 * Per-request context passed to every tool.
 *
 * @param userEmail taken from the verified JWT
 * @param today     the current date where the user is, not where the server is
 */
public record ToolContext(String userEmail, LocalDate today) {
}

package com.springboot.api.expensetracker.agent.tools;

import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/** Defensive readers for model-supplied arguments. Every failure is an IllegalArgumentException with a clear message. */
final class ToolArguments {

    private ToolArguments() {
    }

    static String optionalText(JsonNode args, String field) {
        JsonNode node = args.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        String value = node.asString("").trim();
        return value.isEmpty() ? null : value;
    }

    static String requiredText(JsonNode args, String field) {
        String value = optionalText(args, field);
        if (value == null) {
            throw new IllegalArgumentException(field + " is required.");
        }
        return value;
    }

    static LocalDate optionalDate(JsonNode args, String field) {
        String value = optionalText(args, field);
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(field + " must be in YYYY-MM-DD format, got '" + value + "'.");
        }
    }

    static void requireOrderedRange(LocalDate start, LocalDate end) {
        if (start != null && end != null && start.isAfter(end)) {
            throw new IllegalArgumentException("start_date must be on or before end_date.");
        }
    }

    static int boundedInt(JsonNode args, String field, int defaultValue, int min, int max) {
        JsonNode node = args.get(field);
        int value = node == null || !node.canConvertToInt() ? defaultValue : node.asInt(defaultValue);
        return Math.max(min, Math.min(value, max));
    }
}

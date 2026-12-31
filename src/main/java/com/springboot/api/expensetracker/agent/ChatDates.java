package com.springboot.api.expensetracker.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.agent.llm.ToolCall;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Keeps the assistant's dates in the right year for one chat request. Models tend to fall back on a year from their
 * training: asked about "October", one looked in 2023 and told people they had spent nothing.
 *
 * <p>Two parts: {@link #calendar} works out this week, last week and the last twelve months so the model doesn't have
 * to, and {@link #problemWith} checks every tool call. A date in an old year that the user never named is sent back
 * once, with the most recent match. If the model repeats the call, the user did mean an earlier time ("two years ago").
 */
final class ChatDates {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    private static final Pattern YEAR_WORD = Pattern.compile("\\byears?\\b", Pattern.CASE_INSENSITIVE);

    private final LocalDate today;
    private final String userText;
    private final Set<String> sentBack = new HashSet<>();

    /** @param userTexts what the user wrote in this chat, never what the assistant answered */
    ChatDates(LocalDate today, List<String> userTexts) {
        this.today = today;
        this.userText = String.join("\n", userTexts);
    }

    static String calendar(LocalDate today) {
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        YearMonth month = YearMonth.from(today);
        YearMonth last = month.minusMonths(1);
        String months = IntStream.rangeClosed(0, 11).mapToObj(i -> MONTH.format(month.minusMonths(11 - i))).collect(Collectors.joining(", "));
        return "Weeks run Monday to Sunday: this week started " + monday + ", and last week was " + monday.minusWeeks(1) + " to "
                + monday.minusDays(1) + ". This month started " + month.atDay(1) + ", and last month was " + last.atDay(1) + " to "
                + last.atEndOfMonth() + ". When the user names a month or day without a year, they mean the most recent one. "
                + "The last twelve months are " + months + ".";
    }

    /** What to tell the model when a call uses an old year that the user didn't ask for, or null when it's fine. */
    String problemWith(ToolCall call) {
        LocalDate start;
        LocalDate end;
        try {
            JsonNode args = JSON.readTree(call.argumentsJson() == null ? "" : call.argumentsJson());
            start = date(args, "start_date");
            end = date(args, "end_date");
            if (start == null && end == null) {
                start = date(args, "date");
                end = start;
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException | DateTimeParseException e) {
            return null; // the tool itself explains what is wrong
        }
        LocalDate from = start == null ? end : start;
        if (from == null || !from.plusYears(1).isBefore(today.plusDays(1)) || asked(from) || isAllTime(start, end)
                || !sentBack.add(call.name() + start + end)) {
            return null;
        }
        int years = 1;
        while (!from.plusYears(years + 1).isAfter(today)) {
            years++;
        }
        LocalDate newFrom = from.plusYears(years);
        LocalDate newEnd = end == null ? null : end.isBefore(newFrom) ? end.plusYears(years) : end;
        String better = start == null ? "until " + newFrom
                : end == null ? "from " + newFrom
                : start.equals(end) ? newFrom.toString()
                : newFrom + " to " + newEnd;
        try {
            return JSON.writeValueAsString(Map.of("error", "This looks in " + from.getYear() + ", but the user named no year. "
                    + "The most recent match is " + better + ". Call the tool again with those dates. "
                    + "Only if the user did ask for an earlier time, repeat this call unchanged."));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The user wrote this year, as 2024 or '24, or asked for "last year". */
    private boolean asked(LocalDate from) {
        String year = String.valueOf(from.getYear());
        return Pattern.compile("\\b" + year + "\\b|['’]" + year.substring(2) + "\\b").matcher(userText).find()
                || from.getYear() == today.getYear() - 1 && YEAR_WORD.matcher(userText).find();
    }

    /** From New Year's Day of some early year until now is how a model asks for everything. */
    private boolean isAllTime(LocalDate start, LocalDate end) {
        return start != null && start.getDayOfYear() == 1 && (end == null || !end.isBefore(today));
    }

    private static LocalDate date(JsonNode args, String field) {
        String text = args.path(field).asText("").trim();
        return text.isEmpty() || text.equals("null") ? null : LocalDate.parse(text);
    }
}

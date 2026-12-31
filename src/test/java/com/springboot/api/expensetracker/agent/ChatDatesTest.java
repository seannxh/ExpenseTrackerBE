package com.springboot.api.expensetracker.agent;

import com.springboot.api.expensetracker.agent.llm.ToolCall;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChatDatesTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 11); // a Wednesday

    private static ChatDates asked(String... userTexts) {
        return new ChatDates(TODAY, List.of(userTexts));
    }

    private static ToolCall range(String start, String end) {
        return new ToolCall("1", "get_spending_summary", "{\"start_date\":\"" + start + "\"" + (end == null ? "" : ",\"end_date\":\"" + end + "\"") + "}");
    }

    private static void sentBack(ChatDates dates, ToolCall call, String better) {
        String problem = dates.problemWith(call);
        assertNotNull(problem);
        assertTrue(problem.contains("most recent match is " + better + "."), problem);
    }

    @Test
    void aMonthWithoutAYearIsTheMostRecentOne() {
        sentBack(asked("What did I spend in February?"), range("2023-02-01", "2023-02-28"), "2026-02-01 to 2026-02-28");
        sentBack(asked("And in June?"), range("2023-06-01", "2023-06-30"), "2025-06-01 to 2025-06-30");
        assertNull(asked("And in June?").problemWith(range("2025-06-01", "2025-06-30")), "June 2026 hasn't come yet");
        assertNull(asked("In February?").problemWith(range("2026-02-01", "2026-02-28")));
    }

    @Test
    void sinceAMonthKeepsItsEnd() {
        sentBack(asked("Groceries since January 5?"), range("2023-01-05", "2026-03-11"), "2026-01-05 to 2026-03-11");
        sentBack(asked("Since November"), range("2023-11-01", null), "from 2025-11-01");
        sentBack(asked("From November to January"), range("2023-11-01", "2024-01-31"), "2025-11-01 to 2026-01-31");
    }

    @Test
    void aYearTheUserNamedIsLeftAlone() {
        assertNull(asked("What about June 2023?").problemWith(range("2023-06-01", "2023-06-30")));
        assertNull(asked("June '23?").problemWith(range("2023-06-01", "2023-06-30")));
        assertNull(asked("How was 2024?", "And February?").problemWith(range("2024-02-01", "2024-02-29")), "a follow-up");
        assertNull(asked("How much did I spend last year?").problemWith(range("2025-01-01", "2025-12-31")));
        assertNull(asked("Everything I ever spent").problemWith(range("2000-01-01", null)));
    }

    @Test
    void repeatingTheCallMeansTheUserAskedForIt() {
        ChatDates dates = asked("What did I spend in February three years ago?");
        ToolCall call = range("2023-02-01", "2023-02-28");
        assertNotNull(dates.problemWith(call));
        assertNull(dates.problemWith(call));
    }

    @Test
    void draftsGetTheRightYearToo() {
        ToolCall draft = new ToolCall("1", "draft_expense", "{\"title\":\"Lunch\",\"amount\":12,\"date\":\"2023-03-02\"}");
        sentBack(asked("Lunch on March 2 was 12"), draft, "2026-03-02");
    }

    @Test
    void leavesBadArgumentsToTheTool() {
        assertNull(asked("hi").problemWith(new ToolCall("1", "get_expenses", "not json")));
        assertNull(asked("hi").problemWith(new ToolCall("1", "get_expenses", "{\"start_date\":\"June\"}")));
        assertNull(asked("hi").problemWith(new ToolCall("1", "get_expenses", "{\"limit\":5}")));
        assertNull(asked("hi").problemWith(new ToolCall("1", "get_expenses", null)));
    }

    @Test
    void theCalendarIsWorkedOutForTheModel() {
        String calendar = ChatDates.calendar(TODAY);
        assertTrue(calendar.contains("this week started 2026-03-09, and last week was 2026-03-02 to 2026-03-08."), calendar);
        assertTrue(calendar.contains("last month was 2026-02-01 to 2026-02-28."), calendar);
        assertTrue(calendar.contains("are April 2025, May 2025,") && calendar.endsWith("February 2026, March 2026."), calendar);
        assertTrue(ChatDates.calendar(LocalDate.of(2026, 3, 8)).contains("this week started 2026-03-02"), "Sunday ends the week");
    }
}

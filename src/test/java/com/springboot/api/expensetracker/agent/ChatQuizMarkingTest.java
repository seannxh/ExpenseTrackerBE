package com.springboot.api.expensetracker.agent;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.agent.llm.ChatCompletion;
import com.springboot.api.expensetracker.agent.llm.ChatCompletionClient;
import com.springboot.api.expensetracker.agent.llm.LlmException;
import com.springboot.api.expensetracker.agent.llm.ToolCall;
import com.springboot.api.expensetracker.agent.tools.ToolRegistry;
import com.springboot.api.expensetracker.repository.ExpenseRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks the quiz itself, for free: a scripted AI that looks up the right things gets all thirty right, reading each
 * number from what the real tools return, and one that slips loses the check it should lose.
 */
@SpringBootTest
@ActiveProfiles("test")
class ChatQuizMarkingTest {

    @Autowired ToolRegistry tools;
    @Autowired UserRepository users;
    @Autowired ExpenseRepository expenses;
    @Autowired ObjectMapper json;

    private ChatQuiz quiz;
    private String email;

    @BeforeEach
    void load() throws Exception {
        quiz = new ChatQuiz(json);
        email = ChatQuizData.save(quiz.quiz, users, expenses);
    }

    /** Knows what to look up, but gets its numbers from the tools only. */
    private class Scripted implements ChatCompletionClient {
        UnaryOperator<Map<String, Object>> args = a -> a;
        UnaryOperator<String> toolName = n -> n;
        UnaryOperator<String> answer = a -> a;

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public ChatCompletion complete(String userEmail, List<Map<String, Object>> messages, List<Map<String, Object>> definitions) {
            String ask = messages.stream().filter(m -> "user".equals(m.get("role"))).findFirst().orElseThrow().get("content").toString();
            ChatQuiz.Question q = quiz.quiz.questions().stream().filter(x -> x.ask().equals(ask)).findFirst().orElseThrow();
            List<String> results = messages.stream().filter(m -> "tool".equals(m.get("role"))).map(m -> m.get("content").toString()).toList();
            List<ToolCall> calls = results.isEmpty() ? calls(q) : List.of();
            return calls.isEmpty()
                    ? new ChatCompletion(answer.apply(answerTo(q, results)), List.of(), Map.of("role", "assistant"))
                    : new ChatCompletion(null, calls, Map.of("role", "assistant"));
        }

        private List<ToolCall> calls(ChatQuiz.Question q) {
            List<ToolCall> calls = new ArrayList<>();
            for (ChatQuiz.Call c : q.calls()) {
                Map<String, Object> a = new HashMap<>(Map.of("start_date", c.start().toString(), "end_date", c.end().toString()));
                if (c.category() != null) {
                    a.put("category", c.category());
                }
                calls.add(call(calls.size(), c.tools().get(0), a));
            }
            for (ChatQuiz.Draft d : q.drafts()) {
                calls.add(call(calls.size(), "draft_expense", new HashMap<>(Map.of("title", d.title().isEmpty() ? "Shop" : d.title(),
                        "amount", d.amount(), "category", d.categories().get(0), "date", d.date().toString()))));
            }
            return calls;
        }

        private ToolCall call(int i, String name, Map<String, Object> a) {
            try {
                return new ToolCall("call_" + i, toolName.apply(name), json.writeValueAsString(args.apply(a)));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private String answerTo(ChatQuiz.Question q, List<String> results) {
        if (q.find() == null) {
            return "How much was it?";
        }
        try {
            List<JsonNode> r = new ArrayList<>();
            for (String s : results) {
                r.add(json.readTree(s));
            }
            JsonNode first = r.get(0);
            List<JsonNode> rows = new ArrayList<>();
            first.path("expenses").forEach(rows::add);
            return switch (q.find()) {
                case "total" -> "That comes to $" + first.path("total_spent").decimalValue().toPlainString() + ".";
                case "top" -> first.at("/by_category/0/category").asString() + ", at $" + first.at("/by_category/0/total").decimalValue().toPlainString() + ".";
                case "difference" -> "The difference is $" + first.path("total_spent").decimalValue()
                        .subtract(r.get(1).path("total_spent").decimalValue()).toPlainString() + ".";
                case "count" -> "You did that " + first.path("total_matching").asInt() + " times.";
                case "newest" -> "$" + rows.stream().filter(e -> q.calls().get(0).category().equals(e.path("category").asString()))
                        .findFirst().orElseThrow().path("amount").asString();
                case "largest" -> "$" + rows.stream().map(e -> e.path("amount").decimalValue()).max(BigDecimal::compareTo).orElseThrow();
                default -> "$" + rows.stream().filter(e -> q.find().equals("on:" + e.path("date").asString())).findFirst().orElseThrow().path("amount").asString();
            };
        } catch (Exception e) {
            return "I couldn't work that out.";
        }
    }

    private List<ChatQuiz.Mark> run(ChatCompletionClient ai) {
        return quiz.run(ai, tools, email);
    }

    @Test
    void theRightLookupsGiveAllThirtyKnownNumbers() {
        List<ChatQuiz.Mark> marks = run(new Scripted());
        assertEquals(30, marks.size());
        assertTrue(marks.stream().allMatch(ChatQuiz.Mark::right), () -> ChatQuiz.report(marks, 30));
        assertTrue(ChatQuiz.report(marks, 30).startsWith("## Chat quiz: 30 of 30 right"));
    }

    @Test
    void wrongDatesLoseTheDatesCheck() {
        Scripted ai = new Scripted();
        ai.args = a -> {
            a.computeIfPresent("start_date", (k, v) -> "2026-10-31".compareTo(v.toString()) < 0 ? "2026-10-31" : "2026-08-02");
            return a;
        };
        List<ChatQuiz.Mark> marks = run(ai);
        assertTrue(marks.stream().filter(m -> !m.question().calls().isEmpty()).allMatch(m -> Boolean.FALSE.equals(m.dates())), () -> ChatQuiz.report(marks, 30));
        assertTrue(marks.stream().filter(m -> !m.question().calls().isEmpty()).allMatch(m -> m.tool() && m.category()));
    }

    @Test
    void aMissingCategoryAndAWrongNumberAreCaught() {
        Scripted ai = new Scripted();
        ai.args = a -> {
            if (a.containsKey("start_date")) {
                a.remove("category");
            }
            return a;
        };
        ChatQuiz.Mark groceries = run(ai).get(2);
        assertEquals(List.of(true, true, false, false), List.of(groceries.tool(), groceries.dates(), groceries.category(), groceries.number()));

        ai = new Scripted();
        ai.answer = a -> "About $3.";
        assertTrue(run(ai).stream().filter(m -> m.question().number() != null).noneMatch(m -> m.number()));
    }

    @Test
    void theWrongToolIsCaughtAndSoIsAnInventedAnswer() {
        Scripted ai = new Scripted();
        ai.toolName = n -> n.equals("get_spending_summary") ? "get_expenses" : n;
        assertFalse(run(ai).get(0).tool());

        ChatCompletionClient guesses = new Scripted() {
            @Override
            public ChatCompletion complete(String userEmail, List<Map<String, Object>> messages, List<Map<String, Object>> definitions) {
                return new ChatCompletion("You spent $2,422.33.", List.of(), Map.of("role", "assistant"));
            }
        };
        ChatQuiz.Mark guessed = run(guesses).get(0);
        assertTrue(guessed.number(), "right by luck");
        assertFalse(guessed.right(), "but it never looked");
    }

    @Test
    void draftsNeedTheRightAmountAndDay() {
        Scripted ai = new Scripted();
        ai.args = a -> {
            a.computeIfPresent("date", (k, v) -> "2026-11-16");
            return a;
        };
        List<ChatQuiz.Mark> drafts = run(ai).stream().filter(m -> !m.question().drafts().isEmpty()).toList();
        assertEquals(3, drafts.size());
        assertTrue(drafts.stream().allMatch(m -> m.number() && m.category() && !m.dates()));
    }

    @Test
    void stopsWhenTheAccountCantAnswer() {
        ChatCompletionClient broke = new Scripted() {
            @Override
            public ChatCompletion complete(String userEmail, List<Map<String, Object>> messages, List<Map<String, Object>> definitions) {
                throw new LlmException(LlmException.Reason.QUOTA_EXHAUSTED, "no credit", null);
            }
        };
        List<ChatQuiz.Mark> marks = run(broke);
        assertEquals(1, marks.size());
        assertFalse(marks.get(0).right());
    }

    @Test
    void readsNumbersTheWayPeopleWriteThem() {
        assertTrue(ChatQuiz.states("You spent **$2,422.33** in October.", new BigDecimal("2422.33")));
        assertTrue(ChatQuiz.states("It was $370.", new BigDecimal("370.00")));
        assertTrue(ChatQuiz.states("You bought gas twice, so two times.", new BigDecimal("2")));
        assertTrue(ChatQuiz.states("You didn't spend anything on travel in October.", BigDecimal.ZERO));
        assertTrue(ChatQuiz.states("You spent $0.00 on travel.", BigDecimal.ZERO));
        assertFalse(ChatQuiz.states("You spent $412.36 on travel.", BigDecimal.ZERO));
        assertFalse(ChatQuiz.states("It was $12,422.33.", new BigDecimal("2422.33")));
    }
}

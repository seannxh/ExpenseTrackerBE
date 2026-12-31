package com.springboot.api.expensetracker.agent;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.agent.llm.ChatCompletion;
import com.springboot.api.expensetracker.agent.llm.ChatCompletionClient;
import com.springboot.api.expensetracker.agent.llm.LlmException;
import com.springboot.api.expensetracker.agent.llm.ToolCall;
import com.springboot.api.expensetracker.agent.tools.ToolRegistry;
import com.springboot.api.expensetracker.dto.ChatResponse;
import com.springboot.api.expensetracker.dto.ExpenseDraft;
import com.springboot.api.expensetracker.model.EntryKind;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Thirty questions for the chat on made-up expenses with known totals ({@code chat-quiz.json}), and how to mark them.
 * The real agent, tools and database are used; only the date is fixed. {@link ChatQuizMarkingTest} checks the marking
 * with a scripted AI. {@link ChatQuizRealRun} asks the real one, which costs money and is only started by hand.
 */
final class ChatQuiz {

    record Row(LocalDate date, String title, BigDecimal amount, String category, EntryKind kind) {
    }

    /** A lookup the question needs. Any of {@code tools} will do. */
    record Call(List<String> tools, LocalDate start, LocalDate end, String category, boolean anyCategory) {
    }

    record Draft(String title, BigDecimal amount, List<String> categories, LocalDate date) {
    }

    /** {@code find} says where the number is in what the tools return, for the scripted AI. */
    record Question(String ask, List<Call> calls, List<Draft> drafts, BigDecimal number, String says, String find, String note) {
    }

    record Quiz(LocalDate today, String zone, List<Row> rows, List<Question> questions) {
    }

    /** Null in a check means that the question doesn't have that part. */
    record Mark(Question question, Boolean tool, Boolean dates, Boolean category, Boolean number, List<ToolCall> calls,
                String answer, LlmException.Reason failure) {

        boolean right() {
            return failure == null && !Boolean.FALSE.equals(tool) && !Boolean.FALSE.equals(dates)
                    && !Boolean.FALSE.equals(category) && !Boolean.FALSE.equals(number);
        }
    }

    private static final String DRAFT = "draft_expense";
    private static final Pattern NUMBER = Pattern.compile("(\\$\\s?)?(\\d{1,3}(?:,\\d{3})+|\\d+)(\\.\\d+)?");
    private static final List<String> WORDS = List.of("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten");

    private final ObjectMapper json;
    final Quiz quiz;

    ChatQuiz(ObjectMapper json) throws IOException {
        this.json = json;
        this.quiz = json.readValue(ChatQuiz.class.getResourceAsStream("/chat-quiz.json"), Quiz.class);
    }

    /** Asks every question as a new chat. Stops early when the AI's account can't answer any of them. */
    List<Mark> run(ChatCompletionClient ai, ToolRegistry tools, String userEmail) {
        ZoneId zone = ZoneId.of(quiz.zone());
        Clock clock = Clock.fixed(quiz.today().atTime(LocalTime.NOON).atZone(zone).toInstant(), zone);
        List<Mark> marks = new ArrayList<>();
        for (Question q : quiz.questions()) {
            Recorder recorder = new Recorder(ai);
            ChatResponse reply = new ExpenseAgentService(recorder, tools, ExpenseAgentService.DEFAULT_MAX_STEPS, clock)
                    .chat(q.ask(), List.of(), quiz.zone(), userEmail);
            marks.add(mark(q, recorder.calls, reply, recorder.failure));
            if (recorder.failure == LlmException.Reason.AUTHENTICATION || recorder.failure == LlmException.Reason.QUOTA_EXHAUSTED) {
                break;
            }
        }
        return marks;
    }

    private static final class Recorder implements ChatCompletionClient {
        private final ChatCompletionClient ai;
        private final List<ToolCall> calls = new ArrayList<>();
        private LlmException.Reason failure;

        private Recorder(ChatCompletionClient ai) {
            this.ai = ai;
        }

        @Override
        public boolean isConfigured() {
            return ai.isConfigured();
        }

        @Override
        public ChatCompletion complete(String userEmail, List<Map<String, Object>> messages, List<Map<String, Object>> tools) {
            try {
                ChatCompletion completion = ai.complete(userEmail, messages, tools);
                calls.addAll(completion.toolCalls());
                return completion;
            } catch (LlmException e) {
                failure = e.getReason();
                throw e;
            }
        }
    }

    Mark mark(Question q, List<ToolCall> made, ChatResponse reply, LlmException.Reason failure) {
        Boolean tool;
        Boolean dates = null;
        Boolean category = null;
        Boolean number = null;
        if (!q.drafts().isEmpty()) {
            List<ExpenseDraft> drafts = reply.pendingExpenses();
            boolean all = drafts.size() == q.drafts().size();
            tool = all;
            // Pair by amount. Each expected draft needs one of its own.
            number = all && q.drafts().stream().allMatch(d -> byAmount(drafts, d) != null);
            dates = all && q.drafts().stream().allMatch(d -> byAmount(drafts, d) != null && byAmount(drafts, d).date().equals(d.date()));
            category = all && q.drafts().stream().allMatch(d -> byAmount(drafts, d) != null
                    && d.categories().contains(byAmount(drafts, d).category())
                    && byAmount(drafts, d).title().toLowerCase(Locale.ROOT).contains(d.title().toLowerCase(Locale.ROOT)));
        } else if (q.calls().isEmpty()) {
            // Nothing to look up, and above all nothing to draft. A needless lookup is wrong too: it costs time and money.
            tool = made.isEmpty();
        } else {
            boolean drafted = made.stream().anyMatch(c -> c.name().equals(DRAFT));
            tool = !drafted;
            dates = true;
            category = true;
            for (Call wanted : q.calls()) {
                // The call that fits best counts, so an extra lookup on the way is no mistake.
                ToolCall best = made.stream().max(Comparator.comparingInt(c -> fit(wanted, c))).orElse(null);
                tool &= best != null && wanted.tools().contains(best.name());
                dates &= best != null && sameDays(wanted, best);
                category &= best != null && sameCategory(wanted, best);
            }
        }
        if (q.number() != null) {
            String text = reply.response();
            number = states(text, q.number()) && (q.says() == null
                    || text.toLowerCase(Locale.ROOT).contains(q.says().toLowerCase(Locale.ROOT)));
        }
        return new Mark(q, tool, dates, category, number, List.copyOf(made), reply.response(), failure);
    }

    private static ExpenseDraft byAmount(List<ExpenseDraft> drafts, Draft wanted) {
        return drafts.stream().filter(d -> d.amount().compareTo(wanted.amount()) == 0).findFirst().orElse(null);
    }

    private int fit(Call wanted, ToolCall c) {
        return (wanted.tools().contains(c.name()) ? 1 : 0) + (sameDays(wanted, c) ? 2 : 0) + (sameCategory(wanted, c) ? 2 : 0);
    }

    /** Ranges are the same when they cover the same days with data: "until today" is as good as "until month end". */
    private boolean sameDays(Call wanted, ToolCall c) {
        try {
            JsonNode a = json.readTree(c.argumentsJson());
            LocalDate start = date(a, "start_date", LocalDate.MIN);
            LocalDate end = date(a, "end_date", LocalDate.MAX);
            return notBeforeData(start).equals(notBeforeData(wanted.start())) && notAfterToday(end).equals(notAfterToday(wanted.end()));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean sameCategory(Call wanted, ToolCall c) {
        if (wanted.anyCategory()) {
            return true;
        }
        try {
            String actual = json.readTree(c.argumentsJson()).path("category").asString("").trim();
            return actual.equalsIgnoreCase(wanted.category() == null ? "" : wanted.category());
        } catch (JacksonException e) {
            return false;
        }
    }

    private static LocalDate date(JsonNode args, String field, LocalDate otherwise) {
        String text = args.path(field).asString("").trim();
        return text.isEmpty() || text.equals("null") ? otherwise : LocalDate.parse(text);
    }

    private LocalDate notBeforeData(LocalDate day) {
        LocalDate first = quiz.rows().get(0).date();
        return day.isBefore(first) ? first : day;
    }

    private LocalDate notAfterToday(LocalDate day) {
        return day.isAfter(quiz.today()) ? quiz.today() : day;
    }

    /** Whether the answer gives this number. For zero: that it gives no other amount of money. */
    static boolean states(String text, BigDecimal wanted) {
        Matcher m = NUMBER.matcher(text);
        boolean otherMoney = false;
        while (m.find()) {
            BigDecimal n = new BigDecimal(m.group(2).replace(",", "") + (m.group(3) == null ? "" : m.group(3)));
            if (n.compareTo(wanted) == 0 && (wanted.signum() != 0 || m.group(1) != null)) {
                return true;
            }
            otherMoney |= m.group(1) != null;
        }
        if (wanted.signum() == 0) {
            return !otherMoney;
        }
        return wanted.compareTo(BigDecimal.TEN) <= 0 && wanted.stripTrailingZeros().scale() <= 0
                && Arrays.asList(text.toLowerCase(Locale.ROOT).split("\\W+")).contains(WORDS.get(wanted.intValueExact()));
    }

    static String report(List<Mark> marks, int asked) {
        StringBuilder out = new StringBuilder("## Chat quiz: " + marks.stream().filter(Mark::right).count() + " of " + asked + " right\n\n");
        out.append("| Check | Right |\n|---|---|\n");
        line(out, "Chose the right tool", marks.stream().map(Mark::tool).toList());
        line(out, "Right dates", marks.stream().map(Mark::dates).toList());
        line(out, "Right category", marks.stream().map(Mark::category).toList());
        line(out, "Right number", marks.stream().map(Mark::number).toList());
        for (Mark m : marks) {
            if (m.right()) {
                continue;
            }
            out.append("\n**").append(m.question().ask()).append("**\n\n");
            if (m.failure() != null) {
                out.append("- The AI didn't answer: ").append(m.failure()).append('\n');
                continue;
            }
            List<String> wrong = new ArrayList<>();
            if (Boolean.FALSE.equals(m.tool())) wrong.add("tool");
            if (Boolean.FALSE.equals(m.dates())) wrong.add("dates");
            if (Boolean.FALSE.equals(m.category())) wrong.add("category");
            if (Boolean.FALSE.equals(m.number())) wrong.add("number");
            out.append("- Wrong: ").append(String.join(", ", wrong)).append('\n');
            m.calls().forEach(c -> out.append("- It called `").append(c.name()).append(' ').append(c.argumentsJson().replaceAll("\\s+", " ")).append("`\n"));
            out.append("- It said: ").append(m.answer().replaceAll("\\s+", " ")).append('\n');
            if (m.question().number() != null) {
                out.append("- Expected: ").append(m.question().number()).append('\n');
            }
        }
        return out.toString();
    }

    private static void line(StringBuilder out, String name, List<Boolean> checks) {
        out.append("| ").append(name).append(" | ").append(checks.stream().filter(Boolean.TRUE::equals).count())
                .append(" of ").append(checks.stream().filter(Objects::nonNull).count()).append(" |\n");
    }
}

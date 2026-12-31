package com.springboot.api.expensetracker.agent;

import com.springboot.api.expensetracker.agent.llm.ChatCompletion;
import com.springboot.api.expensetracker.agent.llm.ChatCompletionClient;
import com.springboot.api.expensetracker.agent.llm.LlmException;
import com.springboot.api.expensetracker.agent.llm.ToolCall;
import com.springboot.api.expensetracker.agent.tools.ToolContext;
import com.springboot.api.expensetracker.agent.tools.ToolRegistry;
import com.springboot.api.expensetracker.agent.tools.ToolResult;
import com.springboot.api.expensetracker.dto.ChatResponse;
import com.springboot.api.expensetracker.dto.ExpenseDraft;
import com.springboot.api.expensetracker.dto.ChatRequest;
import com.springboot.api.expensetracker.service.ChatAiService;
import com.springboot.api.expensetracker.service.UserClock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Tool-calling agent behind {@code POST /api/chat}.
 *
 * <p>Loop: send the conversation and tool menu to the model; if it requests tools, run them through the
 * {@link ToolRegistry} and append the results; repeat until the model answers in text or {@code maxSteps}
 * is reached. The agent can read and summarize expenses and draft new ones, but it cannot save anything:
 * a draft is returned to the client, and only the user's explicit Confirm persists it.
 */
@Service
public class ExpenseAgentService implements ChatAiService {

    private static final Logger log = LoggerFactory.getLogger(ExpenseAgentService.class);

    static final int DEFAULT_MAX_STEPS = 6;
    static final int MAX_HISTORY_TURNS = 10;
    static final int MAX_CITED = 100;

    static final String NOT_CONFIGURED_REPLY = "The AI assistant is not configured on this server.";
    static final String STEP_LIMIT_REPLY = "That took more steps than I'm allowed. Try a simpler or more specific question.";

    private final ChatCompletionClient llm;
    private final ToolRegistry tools;
    private final int maxSteps;
    private final Clock clock;

    @Autowired
    public ExpenseAgentService(ChatCompletionClient llm, ToolRegistry tools,
                               @Value("${app.agent.max-steps:" + DEFAULT_MAX_STEPS + "}") int maxSteps) {
        this(llm, tools, maxSteps, Clock.systemDefaultZone());
    }

    ExpenseAgentService(ChatCompletionClient llm, ToolRegistry tools, int maxSteps, Clock clock) {
        this.llm = llm;
        this.tools = tools;
        this.maxSteps = maxSteps;
        this.clock = clock;
    }

    @Override
    public ChatResponse chat(String message, List<ChatRequest.Turn> history, String timezone, String userEmail) {
        if (!llm.isConfigured()) {
            return ChatResponse.text(NOT_CONFIGURED_REPLY);
        }

        LocalDate today = UserClock.today(timezone, clock);
        List<Map<String, Object>> conversation = new ArrayList<>();
        conversation.add(message("system", systemPrompt(today)));
        conversation.addAll(sanitize(history));
        conversation.add(message("user", message.trim()));
        ChatDates dates = new ChatDates(today, conversation.stream().filter(m -> "user".equals(m.get("role")))
                .map(m -> m.get("content").toString()).toList());

        ToolContext context = new ToolContext(userEmail, today);
        List<Map<String, Object>> toolDefinitions = tools.definitions();
        List<ExpenseDraft> drafts = new ArrayList<>();
        Set<Long> cited = new LinkedHashSet<>();

        try {
            for (int step = 1; step <= maxSteps; step++) {
                ChatCompletion completion = llm.complete(userEmail, conversation, toolDefinitions);

                if (!completion.requestsTools()) {
                    log.info("agent.completed steps={} drafted={}", step, drafts.size());
                    return ChatResponse.of(answerOrFallback(completion.content()), drafts, citable(cited));
                }

                conversation.add(completion.rawMessage());
                for (ToolCall call : completion.toolCalls()) {
                    String wrongYear = dates.problemWith(call);
                    if (wrongYear != null) {
                        log.info("agent.wrong_year step={} tool={}", step, call.name());
                        conversation.add(toolMessage(call.id(), wrongYear));
                        continue;
                    }
                    ToolResult result = tools.execute(call.name(), call.argumentsJson(), context);
                    if (result.draft() != null && !drafts.contains(result.draft())) {
                        drafts.add(result.draft());
                    }
                    cited.addAll(result.citedExpenseIds());
                    log.info("agent.tool step={} tool={}", step, call.name());
                    conversation.add(toolMessage(call.id(), result.content()));
                }
            }
            log.warn("agent.step_limit_reached maxSteps={}", maxSteps);
            return ChatResponse.of(STEP_LIMIT_REPLY, drafts, List.of());
        } catch (LlmException e) {
            return ChatResponse.text(userMessageFor(e.getReason()));
        }
    }

    /** Highlighting everything points at nothing, so broad answers cite no rows. */
    private static List<Long> citable(Set<Long> ids) {
        return ids.size() > MAX_CITED ? List.of() : List.copyOf(ids);
    }

    private static String systemPrompt(LocalDate today) {
        return String.join("\n",
                "You are Ledgerly Assistant, a concise budgeting helper inside an expense tracker app.",
                "Today is " + today.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + ", " + today + ".",
                ChatDates.calendar(today),
                "Use the tools to look up the user's real expenses before answering questions about their spending. "
                        + "Never invent numbers or expenses.",
                "For 'how much did I spend' questions, prefer get_spending_summary with an explicit date range.",
                "Only call draft_expense when the user clearly wants to log an expense. If the amount or what it was "
                        + "for is missing, ask first. Call it once for each expense when the user mentions several. Pick the closest category from the allowed list.",
                "draft_expense does NOT save anything. After drafting, ask the user in one short sentence to "
                        + "check the details shown and save or discard them. Never claim it was saved.",
                "You cannot edit or delete expenses; point the user to the Transactions page for that.",
                "Answer in plain language, in US dollars, in a few sentences. General budgeting tips need no tools.");
    }

    private static List<Map<String, Object>> sanitize(List<ChatRequest.Turn> history) {
        if (history == null || history.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (ChatRequest.Turn turn : history.subList(Math.max(0, history.size() - MAX_HISTORY_TURNS), history.size())) {
            if (turn == null || turn.getContent() == null || turn.getContent().isBlank()) {
                continue;
            }
            // Defense in depth on top of bean validation: only plain user/assistant text reaches the model.
            if ("user".equals(turn.getRole()) || "assistant".equals(turn.getRole())) {
                out.add(message(turn.getRole(), turn.getContent().trim()));
            }
        }
        return out;
    }

    private static Map<String, Object> message(String role, String content) {
        Map<String, Object> m = new HashMap<>();
        m.put("role", role);
        m.put("content", content);
        return m;
    }

    private static Map<String, Object> toolMessage(String toolCallId, String content) {
        Map<String, Object> m = new HashMap<>();
        m.put("role", "tool");
        m.put("tool_call_id", toolCallId);
        m.put("content", content);
        return m;
    }

    private static String answerOrFallback(String content) {
        return content == null || content.isBlank() ? "I'm not sure how to help with that yet." : content.trim();
    }

    static String userMessageFor(LlmException.Reason reason) {
        return switch (reason) {
            case QUOTA_EXHAUSTED -> "The AI assistant's OpenAI account has no credit left. Add credit under Billing on the OpenAI dashboard.";
            case RATE_LIMITED -> "The AI service is busy right now. Please try again in a few seconds.";
            case AUTHENTICATION -> "The AI assistant's API key was rejected. Please check the server configuration.";
            case REJECTED -> "The AI service couldn't process that request. Please try again later.";
            case UNAVAILABLE -> "The AI service didn't respond in time. Please try again later.";
            case USER_DAILY_LIMIT -> "That's all the AI help I can give you today. Please ask again tomorrow. Everything else in Ledgerly still works.";
            case APP_DAILY_LIMIT -> "Ledgerly's AI has done all it can for today. Please ask again tomorrow. Everything else still works.";
            case BUDGET_UNKNOWN -> "I can't answer right now. Please try again in a few minutes.";
        };
    }
}

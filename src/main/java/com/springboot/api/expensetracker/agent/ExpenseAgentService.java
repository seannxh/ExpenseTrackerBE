package com.springboot.api.expensetracker.agent;

import com.springboot.api.expensetracker.model.ChatAiModel;
import com.springboot.api.expensetracker.service.ChatAiService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.time.LocalDate;
import java.util.*;

/**
 * The AI agent behind the chat widget.
 *
 * Instead of stuffing every expense into one prompt, the model gets a goal (the user's
 * question) and a menu of tools. Each loop it either answers, or asks for a tool; we run
 * the tool, hand back the result, and loop again until it answers or we hit MAX_STEPS.
 */
@Service
public class ExpenseAgentService implements ChatAiService {

    private static final Logger log = LoggerFactory.getLogger(ExpenseAgentService.class);

    static final int MAX_STEPS = 6;          // safety cap: no runaway loops (also caps API cost)
    static final int MAX_HISTORY = 10;       // earlier chat turns we pass along for context
    static final int MAX_MESSAGE_CHARS = 2000;

    private final OpenAiClient openAi;
    private final ExpenseTools tools;

    public ExpenseAgentService(OpenAiClient openAi, ExpenseTools tools) {
        this.openAi = openAi;
        this.tools = tools;
    }

    @Override
    @SuppressWarnings("unchecked")
    public AgentReply chat(String userMessage, List<ChatAiModel.Turn> history, String userEmail) {
        if (userMessage == null || userMessage.isBlank()) {
            return new AgentReply("Ask me something about your spending, or tell me an expense to log.", null);
        }

        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(msg("system", systemPrompt()));
        messages.addAll(cleanHistory(history));
        messages.add(msg("user", trim(userMessage)));

        Map<String, Object> draftExpense = null;

        try {
            for (int step = 1; step <= MAX_STEPS; step++) {
                Map<String, Object> choice = openAi.chat(messages, tools.definitions());
                Map<String, Object> assistant = (Map<String, Object>) choice.get("message");
                List<Map<String, Object>> toolCalls = (List<Map<String, Object>>) assistant.get("tool_calls");

                // No tool requested: the model is done.
                if (toolCalls == null || toolCalls.isEmpty()) {
                    Object content = assistant.get("content");
                    String answer = content == null ? "" : content.toString().trim();
                    log.info("agent done user={} steps={} drafted={}", userEmail, step, draftExpense != null);
                    return new AgentReply(answer.isEmpty() ? "I'm not sure how to help with that yet." : answer, draftExpense);
                }

                // Keep the model's tool request in the conversation, then answer each call.
                messages.add(assistant);
                for (Map<String, Object> call : toolCalls) {
                    Map<String, Object> fn = (Map<String, Object>) call.get("function");
                    String name = String.valueOf(fn.get("name"));
                    String args = fn.get("arguments") == null ? "{}" : fn.get("arguments").toString();

                    ExpenseTools.ToolResult result = tools.execute(name, args, userEmail);
                    if (result.draftExpense != null) draftExpense = result.draftExpense; // latest draft wins
                    log.info("agent step={} user={} tool={} args={}", step, userEmail, name, args);

                    Map<String, Object> toolMsg = new HashMap<>();
                    toolMsg.put("role", "tool");
                    toolMsg.put("tool_call_id", call.get("id"));
                    toolMsg.put("content", result.content);
                    messages.add(toolMsg);
                }
            }

            log.warn("agent hit MAX_STEPS user={}", userEmail);
            return new AgentReply("That took more steps than I'm allowed. Try asking a simpler or more specific question.", draftExpense);

        } catch (HttpClientErrorException.TooManyRequests e) {
            return new AgentReply("The AI service is busy or out of quota right now. Please try again in a bit.", null);
        } catch (ResourceAccessException e) {
            return new AgentReply("The AI service took too long to respond. Please try again.", null);
        } catch (Exception e) {
            log.error("agent failed user={}", userEmail, e);
            return new AgentReply("Something went wrong while contacting the AI service. Please try again later.", null);
        }
    }

    private static String systemPrompt() {
        return "You are Ledgerly Assistant, a friendly budgeting helper inside an expense tracker app.\n"
                + "Today's date is " + LocalDate.now() + ".\n"
                + "Use the tools to look up the user's real expenses before answering questions about their spending. "
                + "Never make up numbers or expenses.\n"
                + "For 'how much did I spend' questions, prefer get_spending_summary with a date range.\n"
                + "Only call draft_expense when the user clearly wants to log an expense. If the amount or what it was for is "
                + "missing, ask first. Pick the closest category from the allowed list.\n"
                + "draft_expense does NOT save anything. After drafting, briefly restate the title, amount, category and "
                + "date, and ask the user to tap Confirm to save it or Cancel. Never say it was saved.\n"
                + "You cannot edit or delete expenses; tell the user to do that from the Transactions page.\n"
                + "Keep answers short and use US dollars. General budgeting tips are fine without tools.";
    }

    private static List<Map<String, Object>> cleanHistory(List<ChatAiModel.Turn> history) {
        if (history == null) return List.of();
        List<Map<String, Object>> out = new ArrayList<>();
        int from = Math.max(0, history.size() - MAX_HISTORY);
        for (ChatAiModel.Turn t : history.subList(from, history.size())) {
            if (t == null || t.getContent() == null || t.getContent().isBlank()) continue;
            // Only plain user/assistant text: clients can't inject system or tool messages.
            if (!"user".equals(t.getRole()) && !"assistant".equals(t.getRole())) continue;
            out.add(msg(t.getRole(), trim(t.getContent())));
        }
        return out;
    }

    private static Map<String, Object> msg(String role, String content) {
        Map<String, Object> m = new HashMap<>();
        m.put("role", role);
        m.put("content", content);
        return m;
    }

    private static String trim(String s) {
        String t = s.trim();
        return t.length() > MAX_MESSAGE_CHARS ? t.substring(0, MAX_MESSAGE_CHARS) : t;
    }
}

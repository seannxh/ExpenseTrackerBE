package com.springboot.api.expensetracker.agent.llm;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** OpenAI Chat Completions adapter with timeouts and provider-error classification. */
@Component
public class OpenAiChatCompletionClient implements ChatCompletionClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiChatCompletionClient.class);
    private static final String DEFAULT_BASE_URL = "https://api.openai.com/v1";
    static final String COMPLETIONS_URL = DEFAULT_BASE_URL + "/chat/completions";
    /** Placeholder the deploy guide uses where a host insists on a value. */
    private static final String NOT_CONFIGURED = "not-configured";

    private static final long GUESSED_TOKENS_PER_IMAGE = 4_000;

    private final RestTemplate restTemplate;
    private final String apiKey;
    private final String model;
    private final String reasoningEffort;
    private final String completionsUrl;
    private final AiBudget budget;

    @Autowired
    public OpenAiChatCompletionClient(RestTemplateBuilder restTemplateBuilder,
                                      @Value("${openai.api.key:}") String apiKey,
                                      @Value("${openai.model:gpt-6-luna}") String model,
                                      @Value("${openai.reasoning-effort:none}") String reasoningEffort,
                                      @Value("${openai.base-url:" + DEFAULT_BASE_URL + "}") String baseUrl,
                                      AiBudget budget) {
        this(restTemplateBuilder
                        .connectTimeout(Duration.ofSeconds(5))
                        .readTimeout(Duration.ofSeconds(30))
                        .build(),
                apiKey, model, reasoningEffort, baseUrl.replaceAll("/+$", "") + "/chat/completions", budget);
    }

    /** Visible for testing: lets tests bind a MockRestServiceServer to the RestTemplate. */
    OpenAiChatCompletionClient(RestTemplate restTemplate, String apiKey, String model, String reasoningEffort,
                               AiBudget budget) {
        this(restTemplate, apiKey, model, reasoningEffort, COMPLETIONS_URL, budget);
    }

    private OpenAiChatCompletionClient(RestTemplate restTemplate, String apiKey, String model, String reasoningEffort,
                                       String completionsUrl, AiBudget budget) {
        this.budget = budget;
        this.completionsUrl = completionsUrl;
        this.restTemplate = restTemplate;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model;
        this.reasoningEffort = reasoningEffort == null ? "" : reasoningEffort.trim();
    }

    @Override
    public boolean isConfigured() {
        return !apiKey.isBlank() && !apiKey.equalsIgnoreCase(NOT_CONFIGURED);
    }

    @Override
    @SuppressWarnings("unchecked")
    public ChatCompletion complete(String userEmail, List<Map<String, Object>> messages, List<Map<String, Object>> tools) {
        AiBudget.Hold hold = budget.reserve(userEmail, guessTokens(messages) + guessTokens(tools));
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(apiKey);
        headers.setContentType(MediaType.APPLICATION_JSON);

        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("messages", messages);
        body.put("temperature", 0.2);
        if (!reasoningEffort.isEmpty()) {
            // Tools and temperature only work here when the model doesn't think first, which also keeps answers cheap.
            body.put("reasoning_effort", reasoningEffort);
        }
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
        }

        Map<String, Object> response;
        try {
            response = restTemplate.postForObject(completionsUrl, new HttpEntity<>(body, headers), Map.class);
        } catch (HttpClientErrorException e) {
            budget.release(hold);
            throw classify(e);
        } catch (RestClientException e) {
            // It may have been charged for, so the money set aside stays counted.
            // Only the type is logged: client messages can echo request details.
            log.warn("OpenAI call failed: {}", e.getClass().getSimpleName());
            throw new LlmException(LlmException.Reason.UNAVAILABLE, "OpenAI unavailable", e);
        }

        if (response != null) {
            settle(hold, response.get("usage"));
        }
        if (response == null || !(response.get("choices") instanceof List<?> choices) || choices.isEmpty()) {
            throw new LlmException(LlmException.Reason.UNAVAILABLE, "OpenAI returned no choices", null);
        }
        Map<String, Object> message = (Map<String, Object>) ((Map<String, Object>) choices.get(0)).get("message");
        return toCompletion(message);
    }

    /** Without token counts in the answer, the money set aside stays counted. */
    private void settle(AiBudget.Hold hold, Object usage) {
        if (usage instanceof Map<?, ?> u && u.get("prompt_tokens") instanceof Number in
                && u.get("completion_tokens") instanceof Number out) {
            log.info("openai.tokens model={} in={} out={}", model, in, out);
            budget.settle(hold, in.longValue(), out.longValue());
        }
    }

    /** A rough count, on the high side for English: a token is about four characters. */
    static long guessTokens(Object part) {
        if (part instanceof Map<?, ?> map) {
            return map.entrySet().stream().mapToLong(e -> guessTokens(e.getKey()) + guessTokens(e.getValue())).sum();
        }
        if (part instanceof Iterable<?> list) {
            long sum = 0;
            for (Object item : list) {
                sum += guessTokens(item);
            }
            return sum;
        }
        String text = String.valueOf(part);
        return text.startsWith("data:image/") ? GUESSED_TOKENS_PER_IMAGE : text.length() / 3 + 1;
    }

    @SuppressWarnings("unchecked")
    static ChatCompletion toCompletion(Map<String, Object> message) {
        List<ToolCall> toolCalls = new ArrayList<>();
        Object rawCalls = message.get("tool_calls");
        if (rawCalls instanceof List<?> calls) {
            for (Object c : calls) {
                Map<String, Object> call = (Map<String, Object>) c;
                Map<String, Object> fn = (Map<String, Object>) call.get("function");
                Object args = fn.get("arguments");
                toolCalls.add(new ToolCall(String.valueOf(call.get("id")), String.valueOf(fn.get("name")),
                        args == null ? "{}" : args.toString()));
            }
        }
        Object content = message.get("content");
        return new ChatCompletion(content == null ? null : content.toString(), toolCalls, message);
    }

    private LlmException classify(HttpClientErrorException e) {
        int status = e.getStatusCode().value();
        LlmException.Reason reason;
        if (status == 429) {
            // OpenAI uses 429 both for "no credit left" and for plain rate limiting.
            String errorBody = e.getResponseBodyAsString();
            reason = errorBody != null && errorBody.contains("insufficient_quota")
                    ? LlmException.Reason.QUOTA_EXHAUSTED
                    : LlmException.Reason.RATE_LIMITED;
        } else if (status == 401 || status == 403) {
            reason = LlmException.Reason.AUTHENTICATION;
        } else {
            reason = LlmException.Reason.REJECTED;
        }
        log.warn("OpenAI request rejected: HTTP {} -> {} (model '{}')", status, reason, model);
        return new LlmException(reason, "OpenAI HTTP " + status, e);
    }
}

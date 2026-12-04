package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.ExpenseModel;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.ExpenseRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import com.springboot.api.expensetracker.security.TokenHasher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ChatAiServiceImpl implements ChatAiService {

    private static final Logger log = LoggerFactory.getLogger(ChatAiServiceImpl.class);
    private static final int MAX_EXPENSES_IN_PROMPT = 200;

    private final String apiKey;
    private final String model;
    private final UserRepository userRepository;
    private final ExpenseRepository expenseRepository;
    private final RestTemplate restTemplate;

    public ChatAiServiceImpl(UserRepository userRepository,
                             ExpenseRepository expenseRepository,
                             RestTemplateBuilder restTemplateBuilder,
                             @Value("${openai.api.key:}") String apiKey,
                             @Value("${openai.model:gpt-4o-mini}") String model) {
        this.userRepository = userRepository;
        this.expenseRepository = expenseRepository;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model;
        this.restTemplate = restTemplateBuilder
                .setConnectTimeout(Duration.ofSeconds(5))
                .setReadTimeout(Duration.ofSeconds(30))
                .build();
    }

    @Override
    public String getAIResponse(String userMessage, String userEmail) {
        UserModel user = userRepository.findByEmailIgnoreCase(TokenHasher.normalizeEmail(userEmail))
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));

        // "not-configured" is the placeholder the deploy guide tells people to use where a host insists on a value
        if (apiKey.isBlank() || apiKey.equalsIgnoreCase("not-configured")) {
            return "The AI assistant is not configured on this server.";
        }

        List<ExpenseModel> expenses = expenseRepository.findByUser(user);
        String expenseSummary = expenses.stream()
                .sorted(Comparator.comparing(ExpenseModel::getDate, Comparator.nullsFirst(Comparator.naturalOrder())).reversed())
                .limit(MAX_EXPENSES_IN_PROMPT)
                .map(e -> e.getTitle() + " (" + e.getCategory() + ", " + e.getDate() + "): $" + e.getAmount())
                .collect(Collectors.joining("; "));

        String fullPrompt = "You are a helpful budgeting assistant. Based on the following user expenses, respond to the question: "
                + userMessage
                + ".\n\nExpenses: " + expenseSummary;

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(apiKey);
        headers.setContentType(MediaType.APPLICATION_JSON);

        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("messages", List.of(Map.of("role", "user", "content", fullPrompt)));

        try {
            ResponseEntity<Map> response = restTemplate.postForEntity(
                    "https://api.openai.com/v1/chat/completions", new HttpEntity<>(body, headers), Map.class);

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> choices = (List<Map<String, Object>>) response.getBody().get("choices");
            @SuppressWarnings("unchecked")
            Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
            return message.get("content").toString();
        } catch (HttpClientErrorException.TooManyRequests e) {
            // OpenAI uses 429 both for "no credit left" (insufficient_quota) and for plain rate limiting.
            String errorBody = e.getResponseBodyAsString();
            boolean noCredit = errorBody != null && errorBody.contains("insufficient_quota");
            log.warn("OpenAI returned 429 ({}) for model '{}'", noCredit ? "insufficient_quota" : "rate limited", model);
            return noCredit
                    ? "The AI assistant's OpenAI account has no credit left. Add credit under Billing on the OpenAI dashboard."
                    : "The AI service is busy right now. Please try again in a few seconds.";
        } catch (HttpClientErrorException e) {
            // The status code explains most setup problems (401 = bad key, 404 = model not available to this key).
            log.warn("OpenAI request rejected with HTTP {} (model '{}')", e.getRawStatusCode(), model);
            return e.getRawStatusCode() == 401
                    ? "The AI assistant's API key was rejected. Please check the server configuration."
                    : "The AI service couldn't process that request. Please try again later.";
        } catch (Exception e) {
            // Only the exception type is logged: messages from the HTTP client can echo request details.
            log.warn("AI service call failed: {}", e.getClass().getSimpleName());
            return "An unexpected error occurred while contacting the AI service. Please try again later.";
        }
    }
}

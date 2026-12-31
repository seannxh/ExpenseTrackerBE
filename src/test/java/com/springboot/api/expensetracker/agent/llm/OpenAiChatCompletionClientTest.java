package com.springboot.api.expensetracker.agent.llm;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** HTTP-level tests for the OpenAI adapter: request shape, tool-call parsing and error classification. */
class OpenAiChatCompletionClientTest {

    private MockRestServiceServer server;
    private OpenAiChatCompletionClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        client = new OpenAiChatCompletionClient(restTemplate, "sk-test", "gpt-6-luna", "none");
    }

    private static List<Map<String, Object>> conversation() {
        return List.of(Map.of("role", "user", "content", "hi"));
    }

    @Test
    void sendsModelAndTools_andParsesToolCalls() {
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer sk-test"))
                .andExpect(jsonPath("$.model").value("gpt-6-luna"))
                .andExpect(jsonPath("$.reasoning_effort").value("none"))
                .andExpect(jsonPath("$.tools[0].function.name").value("get_expenses"))
                .andRespond(withSuccess("""
                        {"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,
                          "tool_calls":[{"id":"call_1","type":"function",
                            "function":{"name":"get_expenses","arguments":"{\\"limit\\":5}"}}]}}]}
                        """, MediaType.APPLICATION_JSON));

        ChatCompletion completion = client.complete(conversation(),
                List.of(Map.of("type", "function", "function", Map.of("name", "get_expenses"))));

        assertTrue(completion.requestsTools());
        assertEquals("call_1", completion.toolCalls().get(0).id());
        assertEquals("get_expenses", completion.toolCalls().get(0).name());
        assertEquals("{\"limit\":5}", completion.toolCalls().get(0).argumentsJson());
        server.verify();
    }

    @Test
    void leavesReasoningOutForOlderModels() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer older = MockRestServiceServer.bindTo(restTemplate).build();
        older.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL))
                .andExpect(jsonPath("$.reasoning_effort").doesNotExist())
                .andRespond(withSuccess("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Hello!\"}}]}",
                        MediaType.APPLICATION_JSON));
        new OpenAiChatCompletionClient(restTemplate, "sk-test", "gpt-4o", "").complete(conversation(), List.of());
        older.verify();
    }

    @Test
    void parsesPlainTextAnswers() {
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL))
                .andRespond(withSuccess("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Hello!\"}}]}",
                        MediaType.APPLICATION_JSON));

        ChatCompletion completion = client.complete(conversation(), List.of());

        assertFalse(completion.requestsTools());
        assertEquals("Hello!", completion.content());
    }

    @Test
    void classifiesQuotaVersusRateLimit() {
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .body("{\"error\":{\"code\":\"insufficient_quota\"}}").contentType(MediaType.APPLICATION_JSON));
        assertEquals(LlmException.Reason.QUOTA_EXHAUSTED,
                assertThrows(LlmException.class, () -> client.complete(conversation(), List.of())).getReason());

        server.reset();
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("{\"error\":{\"code\":\"rate_limit_exceeded\"}}")
                        .contentType(MediaType.APPLICATION_JSON));
        assertEquals(LlmException.Reason.RATE_LIMITED,
                assertThrows(LlmException.class, () -> client.complete(conversation(), List.of())).getReason());
    }

    @Test
    void classifiesAuthAndServerErrors() {
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL)).andRespond(withUnauthorizedRequest());
        assertEquals(LlmException.Reason.AUTHENTICATION,
                assertThrows(LlmException.class, () -> client.complete(conversation(), List.of())).getReason());

        server.reset();
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL)).andRespond(withServerError());
        assertEquals(LlmException.Reason.UNAVAILABLE,
                assertThrows(LlmException.class, () -> client.complete(conversation(), List.of())).getReason());
    }

    @Test
    void treatsBlankOrPlaceholderKeysAsNotConfigured() {
        assertTrue(client.isConfigured());
        assertFalse(new OpenAiChatCompletionClient(new RestTemplate(), " ", "m", "none").isConfigured());
        assertFalse(new OpenAiChatCompletionClient(new RestTemplate(), "not-configured", "m", "none").isConfigured());
    }
}

package com.springboot.api.expensetracker.agent.llm;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** HTTP-level tests for the OpenAI adapter: request shape, tool-call parsing and error classification. */
class OpenAiChatCompletionClientTest {

    private static final String EMAIL = "test@example.com";
    private static final AiBudget.Hold HOLD = new AiBudget.Hold("someone", LocalDate.of(2026, 12, 31), 1);

    private final AiBudget budget = mock(AiBudget.class);
    private MockRestServiceServer server;
    private OpenAiChatCompletionClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        client = new OpenAiChatCompletionClient(restTemplate, "sk-test", "gpt-6-luna", "none", budget);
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

        ChatCompletion completion = client.complete(EMAIL, conversation(),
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
        new OpenAiChatCompletionClient(restTemplate, "sk-test", "gpt-4o", "", budget).complete(EMAIL, conversation(), List.of());
        older.verify();
    }

    @Test
    void parsesPlainTextAnswers() {
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL))
                .andRespond(withSuccess("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Hello!\"}}]}",
                        MediaType.APPLICATION_JSON));

        ChatCompletion completion = client.complete(EMAIL, conversation(), List.of());

        assertFalse(completion.requestsTools());
        assertEquals("Hello!", completion.content());
    }

    @Test
    void classifiesQuotaVersusRateLimit() {
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .body("{\"error\":{\"code\":\"insufficient_quota\"}}").contentType(MediaType.APPLICATION_JSON));
        assertEquals(LlmException.Reason.QUOTA_EXHAUSTED,
                assertThrows(LlmException.class, () -> client.complete(EMAIL, conversation(), List.of())).getReason());

        server.reset();
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("{\"error\":{\"code\":\"rate_limit_exceeded\"}}")
                        .contentType(MediaType.APPLICATION_JSON));
        assertEquals(LlmException.Reason.RATE_LIMITED,
                assertThrows(LlmException.class, () -> client.complete(EMAIL, conversation(), List.of())).getReason());
    }

    @Test
    void classifiesAuthAndServerErrors() {
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL)).andRespond(withUnauthorizedRequest());
        assertEquals(LlmException.Reason.AUTHENTICATION,
                assertThrows(LlmException.class, () -> client.complete(EMAIL, conversation(), List.of())).getReason());

        server.reset();
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL)).andRespond(withServerError());
        assertEquals(LlmException.Reason.UNAVAILABLE,
                assertThrows(LlmException.class, () -> client.complete(EMAIL, conversation(), List.of())).getReason());
    }

    @Test
    void treatsBlankOrPlaceholderKeysAsNotConfigured() {
        assertTrue(client.isConfigured());
        assertFalse(new OpenAiChatCompletionClient(new RestTemplate(), " ", "m", "none", budget).isConfigured());
        assertFalse(new OpenAiChatCompletionClient(new RestTemplate(), "not-configured", "m", "none", budget).isConfigured());
    }

    @Test
    void everyCallIsPaidForFromTheBudget() {
        when(budget.reserve(eq(EMAIL), anyLong())).thenReturn(HOLD);
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL)).andRespond(withSuccess("""
                {"choices":[{"message":{"role":"assistant","content":"Hello"}}],"usage":{"prompt_tokens":900,"completion_tokens":20}}
                """, MediaType.APPLICATION_JSON));
        client.complete(EMAIL, conversation(), List.of());
        verify(budget).settle(HOLD, 900, 20);
    }

    @Test
    void aRefusedCallIsGivenBackAndALostOneStaysCounted() {
        when(budget.reserve(eq(EMAIL), anyLong())).thenReturn(HOLD);
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        assertThrows(LlmException.class, () -> client.complete(EMAIL, conversation(), List.of()));
        verify(budget).release(HOLD);

        server.reset();
        clearInvocations(budget);
        server.expect(requestTo(OpenAiChatCompletionClient.COMPLETIONS_URL)).andRespond(withServerError());
        assertThrows(LlmException.class, () -> client.complete(EMAIL, conversation(), List.of()));
        verify(budget, never()).release(any());
        verify(budget, never()).settle(any(), anyLong(), anyLong());
    }

    @Test
    void withoutBudgetNothingIsSent() {
        when(budget.reserve(eq(EMAIL), anyLong())).thenThrow(new LlmException(LlmException.Reason.USER_DAILY_LIMIT, "used up", null));
        LlmException e = assertThrows(LlmException.class, () -> client.complete(EMAIL, conversation(), List.of()));
        assertEquals(LlmException.Reason.USER_DAILY_LIMIT, e.getReason());
        server.verify(); // no request was expected, and none was made
    }

    @Test
    void aPhotoCountsAsAFixedGuessHoweverBigItIs() {
        String photo = "data:image/jpeg;base64," + "A".repeat(300_000);
        long tokens = OpenAiChatCompletionClient.guessTokens(List.of(Map.of("role", "user", "content",
                List.of(Map.of("type", "image_url", "image_url", Map.of("url", photo))))));
        assertTrue(tokens > 4_000 && tokens < 4_100, "was " + tokens);
    }
}

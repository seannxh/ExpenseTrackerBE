package com.springboot.api.expensetracker.controller;

import com.springboot.api.expensetracker.agent.AgentReply;
import com.springboot.api.expensetracker.agent.ChatRateLimiter;
import com.springboot.api.expensetracker.service.ChatAiService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web-layer test for POST /api/chat: real JSON in, real JSON out, with the agent mocked.
 * Checks the request/response contract the React chat widget depends on.
 */
class ChatAIControllerTest {

    private static final String EMAIL = "test@example.com";

    private ChatAiService chatService;
    private ChatRateLimiter rateLimiter;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        chatService = mock(ChatAiService.class);
        rateLimiter = mock(ChatRateLimiter.class);
        when(rateLimiter.tryAcquire(anyString())).thenReturn(true);
        mvc = MockMvcBuilders.standaloneSetup(new ChatAIController(chatService, rateLimiter)).build();
    }

    private static UsernamePasswordAuthenticationToken auth() {
        return new UsernamePasswordAuthenticationToken(EMAIL, null);
    }

    @Test
    void returnsAnswerAndPendingExpense() throws Exception {
        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("title", "Lunch");
        draft.put("amount", 12.0);
        draft.put("category", "Food");
        draft.put("date", "2026-12-20");
        when(chatService.chat(eq("I spent 12 on lunch"), anyList(), eq(EMAIL)))
                .thenReturn(new AgentReply("Lunch, $12.00. Tap Confirm to save it.", draft));

        mvc.perform(post("/api/chat")
                        .principal(auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"I spent 12 on lunch\",\"history\":[{\"role\":\"user\",\"content\":\"hi\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.response").value("Lunch, $12.00. Tap Confirm to save it."))
                .andExpect(jsonPath("$.pendingExpense.title").value("Lunch"))
                .andExpect(jsonPath("$.pendingExpense.category").value("Food"));
    }

    @Test
    void plainAnswer_hasNoPendingExpense_andUsesEmailFromAuth() throws Exception {
        when(chatService.chat(anyString(), isNull(), anyString())).thenReturn(new AgentReply("Try the 50/30/20 rule.", null));

        mvc.perform(post("/api/chat")
                        .principal(auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"budget tip?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.response").value("Try the 50/30/20 rule."))
                .andExpect(jsonPath("$.pendingExpense").isEmpty());

        verify(chatService).chat(eq("budget tip?"), isNull(), eq(EMAIL));
    }

    @Test
    void overRateLimit_returns429_andSkipsTheAgent() throws Exception {
        when(rateLimiter.tryAcquire(EMAIL)).thenReturn(false);

        mvc.perform(post("/api/chat")
                        .principal(auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"hello\"}"))
                .andExpect(status().isTooManyRequests());

        verifyNoInteractions(chatService);
    }
}

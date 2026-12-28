package com.springboot.api.expensetracker.controller;

import com.springboot.api.expensetracker.dto.ChatResponse;
import com.springboot.api.expensetracker.model.ChatAiModel;
import com.springboot.api.expensetracker.service.ChatAiService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;

/**
 * AI assistant endpoint. Per-client rate limiting is applied upstream by RateLimitFilter
 * (app.security.rate-limit.chat-per-minute).
 */
@RestController
@RequestMapping("/api/chat")
public class ChatAIController {

    private final ChatAiService chatAiService;

    public ChatAIController(ChatAiService chatAiService) {
        this.chatAiService = chatAiService;
    }

    /**
     * Returns {@code {"response": "...", "pendingExpense": {...} | null}}. A pending expense is never saved
     * here; the client confirms it through {@code POST /api/expenses/create}.
     */
    @PostMapping
    public ResponseEntity<ChatResponse> chat(@Valid @RequestBody ChatAiModel request, Authentication authentication) {
        // The user always comes from the verified JWT, never from the request body or the model.
        return ResponseEntity.ok(chatAiService.chat(request.getMessage(), request.getHistory(),
                request.getTimezone(), authentication.getName()));
    }
}

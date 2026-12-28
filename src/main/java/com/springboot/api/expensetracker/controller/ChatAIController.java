package com.springboot.api.expensetracker.controller;

import com.springboot.api.expensetracker.agent.AgentReply;
import com.springboot.api.expensetracker.agent.ChatRateLimiter;
import com.springboot.api.expensetracker.model.ChatAiModel;
import com.springboot.api.expensetracker.service.ChatAiService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/chat")
public class ChatAIController {

    private final ChatAiService chatAIService;
    private final ChatRateLimiter rateLimiter;

    public ChatAIController(ChatAiService chatAIService, ChatRateLimiter rateLimiter) {
        this.chatAIService = chatAIService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping
    public ResponseEntity<?> chat(@RequestBody ChatAiModel request, Authentication authentication) {
        // The user always comes from the JWT, never from the request body or the model.
        String userEmail = authentication.getName();

        if (!rateLimiter.tryAcquire(userEmail)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("response", "You're sending messages too fast. Please wait a minute and try again."));
        }

        AgentReply reply = chatAIService.chat(request.getMessage(), request.getHistory(), userEmail);
        Map<String, Object> body = new HashMap<>();
        body.put("response", reply.getResponse());
        // A drafted expense waiting for the user to tap Confirm (null when there isn't one).
        // Confirming calls the normal POST /api/expenses/create endpoint from the frontend.
        body.put("pendingExpense", reply.getPendingExpense());
        return ResponseEntity.ok(body);
    }
}

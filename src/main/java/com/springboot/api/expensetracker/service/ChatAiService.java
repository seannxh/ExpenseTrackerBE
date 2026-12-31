package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.dto.ChatResponse;
import com.springboot.api.expensetracker.dto.ChatRequest;

import java.util.List;

public interface ChatAiService {

    /**
     * Answers a chat message for the given user.
     *
     * @param message   the new user message
     * @param history   earlier user/assistant turns, oldest first (may be null)
     * @param timezone  IANA zone of the user, e.g. America/Chicago; null or unknown falls back to the server's
     * @param userEmail authenticated user's email (from their session, never the request body)
     */
    ChatResponse chat(String message, List<ChatRequest.Turn> history, String timezone, String userEmail);
}

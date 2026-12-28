package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.dto.ChatResponse;
import com.springboot.api.expensetracker.model.ChatAiModel;

import java.util.List;

public interface ChatAiService {

    /**
     * Answers a chat message for the given user.
     *
     * @param message   the new user message
     * @param history   earlier user/assistant turns, oldest first (may be null)
     * @param userEmail authenticated user's email (from the JWT, never the request body)
     */
    ChatResponse chat(String message, List<ChatAiModel.Turn> history, String userEmail);
}

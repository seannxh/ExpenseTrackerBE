package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.agent.AgentReply;
import com.springboot.api.expensetracker.model.ChatAiModel;

import java.util.List;

public interface ChatAiService {
    AgentReply chat(String userMessage, List<ChatAiModel.Turn> history, String userEmail);
}

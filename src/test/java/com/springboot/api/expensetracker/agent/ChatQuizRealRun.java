package com.springboot.api.expensetracker.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.agent.llm.ChatCompletionClient;
import com.springboot.api.expensetracker.agent.tools.ToolRegistry;
import com.springboot.api.expensetracker.repository.ExpenseRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Asks the real AI all thirty questions, which costs money. Never part of the normal tests: the name doesn't match what
 * Maven runs, and it does nothing without CHAT_QUIZ=real. Start it by hand with the "Chat quiz" workflow.
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "CHAT_QUIZ", matches = "real")
class ChatQuizRealRun {

    @Autowired ChatCompletionClient ai;
    @Autowired ToolRegistry tools;
    @Autowired UserRepository users;
    @Autowired ExpenseRepository expenses;
    @Autowired ObjectMapper json;

    @Test
    void askTheRealAi() throws Exception {
        assertTrue(ai.isConfigured(), "Set OPENAI_API_KEY first");
        ChatQuiz quiz = new ChatQuiz(json);
        int asked = quiz.quiz.questions().size();
        List<ChatQuiz.Mark> marks = quiz.run(ai, tools, ChatQuizData.save(quiz.quiz, users, expenses));
        String report = ChatQuiz.report(marks, asked);
        Files.writeString(Path.of("target", "chat-quiz.md"), report);
        System.out.println(report);
        // A wrong answer is a score, not a failure. An AI that didn't answer makes the score meaningless.
        assertTrue(marks.size() == asked && marks.stream().allMatch(m -> m.failure() == null), "The AI didn't answer every question");
    }
}

package com.springboot.api.expensetracker.agent;

import com.springboot.api.expensetracker.model.ExpenseModel;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.ExpenseRepository;
import com.springboot.api.expensetracker.repository.UserRepository;

import java.util.UUID;

/** Puts the quiz's made-up expenses in the test database, under a user of their own. */
final class ChatQuizData {

    private ChatQuizData() {
    }

    /** Returns the new user's email. */
    static String save(ChatQuiz.Quiz quiz, UserRepository users, ExpenseRepository expenses) {
        UserModel user = new UserModel();
        user.setName("Quiz");
        user.setEmail("quiz" + UUID.randomUUID() + "@example.com");
        UserModel saved = users.save(user);
        expenses.saveAll(quiz.rows().stream().map(r -> {
            ExpenseModel e = new ExpenseModel();
            e.setUser(saved);
            e.setTitle(r.title());
            e.setAmount(r.amount());
            e.setCategory(r.category());
            e.setDate(r.date());
            e.setKind(r.kind());
            return e;
        }).toList());
        return saved.getEmail();
    }
}

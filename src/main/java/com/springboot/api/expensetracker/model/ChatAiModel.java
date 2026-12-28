package com.springboot.api.expensetracker.model;

import java.util.List;

public class ChatAiModel {
    private String message;

    /** Optional earlier turns of the conversation, oldest first. */
    private List<Turn> history;

    public ChatAiModel() {}

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public List<Turn> getHistory() {
        return history;
    }

    public void setHistory(List<Turn> history) {
        this.history = history;
    }

    /** One earlier chat message: role is "user" or "assistant". */
    public static class Turn {
        private String role;
        private String content;

        public Turn() {}

        public Turn(String role, String content) {
            this.role = role;
            this.content = content;
        }

        public String getRole() {
            return role;
        }

        public void setRole(String role) {
            this.role = role;
        }

        public String getContent() {
            return content;
        }

        public void setContent(String content) {
            this.content = content;
        }
    }
}

package com.springboot.api.expensetracker.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Request body of {@code POST /api/chat}. */
public class ChatRequest {

    @NotBlank(message = "Message is required")
    @Size(max = 2000, message = "Message must be at most 2000 characters")
    private String message;

    /** Optional earlier turns (oldest first) so follow-ups like "yes, add it" have context. */
    @Valid
    @Size(max = 20, message = "History can include at most 20 messages")
    private List<Turn> history;

    /** The browser's IANA time zone, so "today" and "yesterday" mean the user's day. */
    @Size(max = 64, message = "Timezone is too long")
    private String timezone;

    public ChatRequest() {}

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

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

    /** One prior chat message. Only user/assistant text is accepted, so clients can't inject system or tool messages. */
    public static class Turn {

        @Pattern(regexp = "user|assistant", message = "History role must be 'user' or 'assistant'")
        private String role;

        @Size(max = 4000, message = "History messages must be at most 4000 characters")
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

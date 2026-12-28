package com.springboot.api.expensetracker.model;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

public class ChatAiModel {
    @NotBlank(message = "Message is required")
    @Size(max = 2000, message = "Message must be at most 2000 characters")
    private String message;

    public ChatAiModel() {}

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}

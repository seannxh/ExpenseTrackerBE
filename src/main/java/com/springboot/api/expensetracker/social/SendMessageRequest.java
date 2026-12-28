package com.springboot.api.expensetracker.social;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A message to a friend: text, a deal post to share, or both. */
public record SendMessageRequest(
        @NotBlank(message = "Who is it for?") String to,
        @Size(max = DirectMessage.MAX_BODY, message = "Messages can be up to " + DirectMessage.MAX_BODY + " characters") String body,
        Long sharedPostId) {
}

package com.springboot.api.expensetracker.community;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;

/** 1 = upvote, -1 = downvote, 0 = clear your vote. */
public record VoteRequest(
        @NotNull(message = "Vote is required")
        @Min(value = -1, message = "Vote must be 1, -1 or 0")
        @Max(value = 1, message = "Vote must be 1, -1 or 0")
        Integer value) {
}

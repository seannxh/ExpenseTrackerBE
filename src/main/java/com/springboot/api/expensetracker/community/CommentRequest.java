package com.springboot.api.expensetracker.community;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

public record CommentRequest(
        @NotBlank(message = "Write something first")
        @Size(max = DealComment.MAX_BODY, message = "Reply is too long") String body,
        /** Optional: the id of the reply this one answers. */
        Long parentId) {
}

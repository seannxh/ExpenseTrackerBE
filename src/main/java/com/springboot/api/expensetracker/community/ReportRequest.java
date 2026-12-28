package com.springboot.api.expensetracker.community;

import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

/** Body for reporting a post. {@code note} is optional extra detail for the reviewer. */
public record ReportRequest(
        @NotNull(message = "Pick a reason") ReportReason reason,
        @Size(max = MAX_NOTE, message = "Note is too long") String note) {

    public static final int MAX_NOTE = 500;
}

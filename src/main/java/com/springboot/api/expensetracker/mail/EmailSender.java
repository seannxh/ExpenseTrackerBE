package com.springboot.api.expensetracker.mail;

/** Pluggable outbound email. Implementations must not log message bodies unless explicitly configured to. */
public interface EmailSender {
    void send(String to, String subject, String body);
}

package com.springboot.api.expensetracker.mail;

/** Pluggable outbound email. Implementations must not log message bodies unless explicitly configured to. */
public interface EmailSender {
    void send(String to, String subject, String body);

    /** A designed email with a plain-text copy. Senders that can't do HTML send the text. */
    default void send(String to, String subject, BrandedEmail.Rendered email) {
        send(to, subject, email.text());
    }
}

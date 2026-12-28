package com.springboot.api.expensetracker.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Default sender: writes to the log instead of sending. Bodies (which contain reset links) are logged only when enabled. */
@Component
@ConditionalOnProperty(name = "app.mail.provider", havingValue = "log", matchIfMissing = true)
public class LoggingEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailSender.class);

    private final boolean logBody;

    public LoggingEmailSender(@Value("${app.mail.log-body:false}") boolean logBody) {
        this.logBody = logBody;
    }

    @Override
    public void send(String to, String subject, String body) {
        log.info("[email:log] to={} subject=\"{}\"", mask(to), subject);
        if (logBody) {
            log.info("[email:log] body:\n{}", body);
        }
    }

    static String mask(String email) {
        int at = email == null ? -1 : email.indexOf('@');
        return at < 1 ? "***" : email.charAt(0) + "***" + email.substring(at);
    }
}

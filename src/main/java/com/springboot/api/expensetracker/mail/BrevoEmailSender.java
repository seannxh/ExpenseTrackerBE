package com.springboot.api.expensetracker.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.HtmlUtils;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Sends through Brevo's web API, because Render's free plan blocks the ports SMTP needs. Enabled with
 * APP_MAIL_PROVIDER=brevo, BREVO_API_KEY, and APP_MAIL_FROM set to a sender verified in Brevo.
 *
 * <p>The key only ever goes out in the request header, and neither it nor the message is logged.
 */
@Component
@ConditionalOnProperty(name = "app.mail.provider", havingValue = "brevo")
public class BrevoEmailSender implements EmailSender {

    static final String SEND_URL = "https://api.brevo.com/v3/smtp/email";

    private static final Logger log = LoggerFactory.getLogger(BrevoEmailSender.class);

    private final RestTemplate http;
    private final String apiKey;
    private final Map<String, String> sender;

    @Autowired
    public BrevoEmailSender(RestTemplateBuilder builder,
                            @Value("${app.mail.brevo.api-key:}") String apiKey,
                            @Value("${app.mail.from}") String from,
                            @Value("${app.mail.from-name:Ledgerly}") String fromName) {
        this(builder.setConnectTimeout(Duration.ofSeconds(5)).setReadTimeout(Duration.ofSeconds(15)).build(),
                apiKey, from, fromName);
    }

    BrevoEmailSender(RestTemplate http, String apiKey, String from, String fromName) {
        this.http = http;
        this.apiKey = apiKey.trim();
        this.sender = Map.of("name", fromName, "email", from.trim());
        if (this.apiKey.isEmpty()) {
            log.error("APP_MAIL_PROVIDER is brevo but BREVO_API_KEY is empty, so no email will be sent");
        }
    }

    @Override
    public void send(String to, String subject, String body) {
        send(to, subject, new BrandedEmail.Rendered(body, HtmlUtils.htmlEscape(body).replace("\n", "<br>")));
    }

    @Override
    public void send(String to, String subject, BrandedEmail.Rendered email) {
        if (apiKey.isEmpty()) {
            throw new IllegalStateException("BREVO_API_KEY is not set");
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.set("api-key", apiKey);
        Map<String, Object> message = Map.of(
                "sender", sender,
                "to", List.of(Map.of("email", to)),
                "subject", subject,
                "htmlContent", email.html(),
                "textContent", email.text());
        try {
            http.postForEntity(SEND_URL, new HttpEntity<>(message, headers), String.class);
        } catch (RestClientResponseException e) {
            // Brevo's answer says what to fix, such as a sender that isn't verified or a server address it doesn't know.
            String answer = e.getResponseBodyAsString();
            throw new IllegalStateException("Brevo refused the email: " + e.getStatusCode().value() + " "
                    + answer.substring(0, Math.min(answer.length(), 300)));
        }
    }
}

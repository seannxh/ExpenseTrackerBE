package com.springboot.api.expensetracker.mail;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.web.client.RestTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** The request Brevo gets, and what happens when it says no. Nothing here reaches Brevo. */
class BrevoEmailSenderTest {

    private static final BrandedEmail.Rendered EMAIL =
            BrandedEmail.builder().heading("Choose a new password").button("Open", "https://app.example.com/x?token=abc").build();

    private final RestTemplate http = new RestTemplate();
    private final MockRestServiceServer brevo = MockRestServiceServer.bindTo(http).build();

    private BrevoEmailSender sender(String key) {
        return new BrevoEmailSender(http, key, "hello@example.com", "Ledgerly");
    }

    @Test
    void sendsBothPartsWithTheKeyInTheHeader() {
        brevo.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("api-key", "test-key"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.sender.email").value("hello@example.com"))
                .andExpect(jsonPath("$.sender.name").value("Ledgerly"))
                .andExpect(jsonPath("$.to[0].email").value("sam@example.com"))
                .andExpect(jsonPath("$.subject").value("Reset your Ledgerly password"))
                .andExpect(jsonPath("$.htmlContent").value(EMAIL.html()))
                .andExpect(jsonPath("$.textContent").value(EMAIL.text()))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"messageId\":\"<1@relay.example.com>\"}"));

        sender(" test-key ").send("sam@example.com", "Reset your Ledgerly password", EMAIL);
        brevo.verify();
    }

    @Test
    void aRefusalSaysWhyButNeverShowsTheKeyOrTheLink() {
        brevo.expect(requestTo(BrevoEmailSender.SEND_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON).body("{\"code\":\"unauthorized\",\"message\":\"Key not found\"}"));

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> sender("test-key").send("sam@example.com", "Hi", EMAIL));
        assertTrue(e.getMessage().contains("401") && e.getMessage().contains("Key not found"));
        assertFalse(e.getMessage().contains("test-key") || e.getMessage().contains("token="));
        assertNull(e.getCause());
    }

    @Test
    void withoutAKeyItNeverCallsBrevo() {
        assertThrows(IllegalStateException.class, () -> sender("").send("sam@example.com", "Hi", EMAIL));
        brevo.verify();
    }

    @Test
    void theProviderSettingPicksTheSender() {
        ApplicationContextRunner app = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RestTemplateAutoConfiguration.class))
                .withUserConfiguration(LoggingEmailSender.class, BrevoEmailSender.class, SmtpEmailSender.class)
                .withPropertyValues("app.mail.from=hello@example.com");
        app.run(c -> assertInstanceOf(LoggingEmailSender.class, c.getBean(EmailSender.class)));
        app.withPropertyValues("app.mail.provider=brevo") // starts without a key too, so a typo can't take the app down
                .run(c -> assertInstanceOf(BrevoEmailSender.class, c.getBean(EmailSender.class)));
    }
}

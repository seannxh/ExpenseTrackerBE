package com.springboot.api.expensetracker;

import tools.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.mail.BrandedEmail;
import com.springboot.api.expensetracker.mail.EmailSender;
import com.springboot.api.expensetracker.model.PasswordResetToken;
import com.springboot.api.expensetracker.repository.PasswordResetTokenRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import com.springboot.api.expensetracker.security.TokenHasher;
import com.springboot.api.expensetracker.service.AuthService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who gets a reset email, what is in it, and when its link stops working. The email itself goes to a fake mailbox. */
@SpringBootTest(properties = "app.security.reset-emails-per-hour=2")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PasswordResetIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired PasswordResetTokenRepository tokens;
    @Autowired AuthService auth;
    @MockitoBean EmailSender mailer;

    private String signUp() throws Exception {
        String email = "r" + UUID.randomUUID() + "@example.com";
        send("signup", Map.of("name", "Sam Rivera", "email", email, "password", "Password1"));
        return email;
    }

    private String send(String path, Map<String, String> body) throws Exception {
        return mvc.perform(post("/api/auth/" + path).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private int reset(String token) throws Exception {
        return mvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("token", token, "newPassword", "Brandnew123"))))
                .andReturn().getResponse().getStatus();
    }

    /** Asks for a reset and waits for the nth email to this address. */
    private BrandedEmail.Rendered ask(String email, int nth) throws Exception {
        send("forgot-password", Map.of("email", email));
        ArgumentCaptor<BrandedEmail.Rendered> mail = ArgumentCaptor.forClass(BrandedEmail.Rendered.class);
        verify(mailer, timeout(5000).times(nth)).send(eq(email), anyString(), mail.capture());
        return mail.getValue();
    }

    private static String tokenIn(BrandedEmail.Rendered mail) {
        Matcher m = Pattern.compile("https://app\\.example\\.com/reset-password\\?token=([\\w-]+)").matcher(mail.text());
        assertTrue(m.find(), "the email should hold the reset link");
        assertTrue(mail.html().contains(m.group()), "the button should open the same link");
        return m.group(1);
    }

    @Test
    void theAnswerIsTheSameForEveryoneAndStrangersGetNoEmail() throws Exception {
        String known = send("forgot-password", Map.of("email", signUp()));
        String stranger = "nobody" + UUID.randomUUID() + "@example.com";
        assertEquals(known, send("forgot-password", Map.of("email", stranger)));
        verify(mailer, after(500).never()).send(eq(stranger), anyString(), any(BrandedEmail.Rendered.class));
    }

    @Test
    void onlyTheHashIsStoredAndANewLinkReplacesTheOldOne() throws Exception {
        String email = signUp();
        String first = tokenIn(ask(email, 1));
        assertTrue(tokens.findByTokenHash(first).isEmpty());
        assertTrue(tokens.findByTokenHash(TokenHasher.sha256(first)).isPresent());

        String second = tokenIn(ask(email, 2));
        assertEquals(400, reset(first));
        assertEquals(200, reset(second));
        assertEquals(400, reset(second)); // once only
    }

    @Test
    void anExpiredLinkIsRefused() throws Exception {
        String token = tokenIn(ask(signUp(), 1));
        PasswordResetToken saved = tokens.findByTokenHash(TokenHasher.sha256(token)).orElseThrow();
        saved.setExpiresAt(Instant.now().minusSeconds(1));
        tokens.save(saved);
        assertEquals(400, reset(token));
    }

    @Test
    void oneAccountGetsOnlySoManyEmailsAnHourAndTheLastLinkStillWorks() throws Exception {
        String email = signUp();
        ask(email, 1);
        String last = tokenIn(ask(email, 2));
        send("forgot-password", Map.of("email", email));
        verify(mailer, after(500).times(2)).send(eq(email), anyString(), any(BrandedEmail.Rendered.class));
        assertEquals(200, reset(last));
    }

    @Test
    void aGoogleAccountIsPointedToGoogleAndGetsNoLink() throws Exception {
        String email = "g" + UUID.randomUUID() + "@example.com";
        auth.handleOAuthLogin(email, "Gia Park", null);
        BrandedEmail.Rendered mail = ask(email, 1);
        assertTrue(mail.text().contains("Continue with Google") && mail.text().contains("https://app.example.com/login"));
        assertFalse(mail.text().contains("token=") || mail.html().contains("token="));
        assertNull(users.findByEmailIgnoreCase(email).orElseThrow().getPassword());
    }

    @Test
    void aMailProblemNeverReachesTheCaller() throws Exception {
        String email = signUp();
        doThrow(new IllegalStateException("Brevo refused the email: 401"))
                .when(mailer).send(eq(email), anyString(), any(BrandedEmail.Rendered.class));
        ask(email, 1); // still 200
    }
}

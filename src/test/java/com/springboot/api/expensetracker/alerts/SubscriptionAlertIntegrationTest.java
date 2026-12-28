package com.springboot.api.expensetracker.alerts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.mail.BrandedEmail;
import com.springboot.api.expensetracker.mail.EmailSender;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The daily job end to end, with the real database and a fake mailbox. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SubscriptionAlertIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired SubscriptionAlertService alerts;
    @MockBean EmailSender mailer;

    private final LocalDate today = LocalDate.now(ZoneId.of("America/Chicago"));

    private record Account(String email, String bearer) {
    }

    private Account signUp(boolean verified) throws Exception {
        String email = "s" + UUID.randomUUID() + "@example.com";
        String body = json.writeValueAsString(Map.of("name", "Sam Rivera", "email", email, "password", "Password1"));
        String r = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UserModel user = users.findByEmailIgnoreCase(email).orElseThrow();
        user.setEmailVerified(verified);
        users.save(user);
        return new Account(email, "Bearer " + json.readTree(r).get("token").asText());
    }

    /** Two monthly charges, so the next one lands two days from today. */
    private void netflix(Account a) throws Exception {
        LocalDate next = today.plusDays(2);
        for (LocalDate d : new LocalDate[]{next.minusMonths(2), next.minusMonths(1)}) {
            mvc.perform(post("/api/expenses/create").header("Authorization", a.bearer()).contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("title", "Netflix", "amount", 15.49,
                                    "category", "Subscriptions", "date", d.toString()))))
                    .andExpect(status().isCreated());
        }
    }

    @Test
    void emailsAVerifiedUserOnce_beforeTheRenewal() throws Exception {
        Account a = signUp(true);
        netflix(a);

        alerts.sendDueAlerts(today);
        alerts.sendDueAlerts(today); // a second run the same day sends nothing new

        ArgumentCaptor<BrandedEmail.Rendered> email = ArgumentCaptor.forClass(BrandedEmail.Rendered.class);
        verify(mailer, times(1)).send(eq(a.email()), eq("Netflix renews soon ($15.49)"), email.capture());
        assertTrue(email.getValue().html().contains("Netflix"));
        assertTrue(email.getValue().text().contains("Hi Sam,"));

        mvc.perform(get("/api/alerts/subscriptions").header("Authorization", a.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Netflix"))
                .andExpect(jsonPath("$[0].nextCharge").value(today.plusDays(2).toString()));
    }

    @Test
    void skipsUnverifiedAddresses_andUsersWhoTurnedAlertsOff() throws Exception {
        Account unverified = signUp(false);
        netflix(unverified);
        Account optedOut = signUp(true);
        netflix(optedOut);
        mvc.perform(put("/api/auth/update").header("Authorization", optedOut.bearer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subscriptionAlerts\":false}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").header("Authorization", optedOut.bearer()))
                .andExpect(jsonPath("$.subscriptionAlerts").value(false));

        alerts.sendDueAlerts(today);

        verify(mailer, never()).send(eq(unverified.email()), anyString(), any(BrandedEmail.Rendered.class));
        verify(mailer, never()).send(eq(optedOut.email()), anyString(), any(BrandedEmail.Rendered.class));
    }
}

package com.springboot.api.expensetracker.pricewatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.mail.BrandedEmail;
import com.springboot.api.expensetracker.mail.EmailSender;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The daily price-drop job end to end, with the real database and a fake mailbox. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PriceDropAlertIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired PriceDropAlertService alerts;
    @MockBean EmailSender mailer;

    private final LocalDate today = LocalDate.now();

    private record Account(String email, String bearer) {
    }

    @BeforeEach
    void quietOtherUsers() {
        // Other tests share the database; only count emails to this test's accounts.
        clearInvocations(mailer);
    }

    private Account signUp(boolean verified) throws Exception {
        String email = "p" + UUID.randomUUID() + "@example.com";
        String body = json.writeValueAsString(Map.of("name", "Sam Rivera", "email", email, "password", "Password1"));
        String r = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UserModel user = users.findByEmailIgnoreCase(email).orElseThrow();
        user.setEmailVerified(verified);
        users.save(user);
        return new Account(email, "Bearer " + json.readTree(r).get("token").asText());
    }

    private long watch(Account a, Map<String, Object> item) throws Exception {
        String r = mvc.perform(post("/api/watched-items").header("Authorization", a.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(item)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(r).get("id").asLong();
    }

    private void saw(Account a, long id, double price) throws Exception {
        mvc.perform(post("/api/watched-items/" + id + "/price").header("Authorization", a.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"price\":" + price + "}")).andExpect(status().isOk());
    }

    @Test
    void aDropIsEmailedOnce_andALowerPriceLaterIsEmailedAgain() throws Exception {
        Account a = signUp(true);
        long id = watch(a, Map.of("name", "AirPods Pro", "store", "Target", "pricePaid", 199.99,
                "purchasedOn", today.minusDays(3).toString()));
        saw(a, id, 149.99);

        alerts.sendDueAlerts(today);
        alerts.sendDueAlerts(today); // a second run the same day sends nothing new

        ArgumentCaptor<BrandedEmail.Rendered> email = ArgumentCaptor.forClass(BrandedEmail.Rendered.class);
        verify(mailer, times(1)).send(eq(a.email()), startsWith("AirPods Pro dropped $50.00: claim it by "), email.capture());
        assertTrue(email.getValue().text().contains("Hi Sam,"));
        assertTrue(email.getValue().text().contains("Ask Target for the difference by"));
        assertTrue(email.getValue().html().contains("You could get $50.00 back"));

        saw(a, id, 139.99);
        alerts.sendDueAlerts(today);
        verify(mailer, times(1)).send(eq(a.email()), startsWith("AirPods Pro dropped $60.00"), any(BrandedEmail.Rendered.class));
    }

    @Test
    void smallDropsArentEmailed_butAClosingWindowIs() throws Exception {
        Account a = signUp(true);
        // Paid $300, saw $290: under 5% of the price, so no drop email yet. Bought 13 days ago, so Target's window
        // closes tomorrow and gets a reminder instead.
        long id = watch(a, Map.of("name", "Monitor", "store", "Target", "pricePaid", 300,
                "purchasedOn", today.minusDays(13).toString()));
        saw(a, id, 290);

        alerts.sendDueAlerts(today);
        alerts.sendDueAlerts(today);
        verify(mailer, times(1)).send(eq(a.email()), eq("1 day left to check the price on Monitor"), any(BrandedEmail.Rendered.class));
    }

    @Test
    void severalItemsShareOneEmail() throws Exception {
        Account a = signUp(true);
        long tv = watch(a, Map.of("name", "TV", "store", "Best Buy", "pricePaid", 500, "purchasedOn", today.minusDays(2).toString()));
        long mixer = watch(a, Map.of("name", "Mixer", "store", "Walmart", "pricePaid", 120, "purchasedOn", today.minusDays(2).toString()));
        saw(a, tv, 450);
        saw(a, mixer, 100);

        alerts.sendDueAlerts(today);
        ArgumentCaptor<BrandedEmail.Rendered> email = ArgumentCaptor.forClass(BrandedEmail.Rendered.class);
        verify(mailer, times(1)).send(eq(a.email()), eq("2 of your purchases need a look"), email.capture());
        assertTrue(email.getValue().text().contains("Total: $70.00 back"));
        assertTrue(email.getValue().text().contains("Return it to Walmart and buy it again by"));
    }

    @Test
    void skipsUnverifiedAddresses_andClosedWindows() throws Exception {
        Account unverified = signUp(false);
        long id = watch(unverified, Map.of("name", "Drone", "store", "Target", "pricePaid", 400, "purchasedOn", today.minusDays(1).toString()));
        saw(unverified, id, 300);

        Account late = signUp(true);
        long old = watch(late, Map.of("name", "Old phone", "store", "Best Buy", "pricePaid", 800, "purchasedOn", today.minusDays(40).toString()));
        saw(late, old, 600);

        alerts.sendDueAlerts(today);
        verify(mailer, never()).send(eq(unverified.email()), anyString(), any(BrandedEmail.Rendered.class));
        verify(mailer, never()).send(eq(late.email()), anyString(), any(BrandedEmail.Rendered.class));
    }

    @Test
    void storeAndItemNamesAreEscapedInTheHtml() throws Exception {
        Account a = signUp(true);
        long id = watch(a, Map.of("name", "<b>Speaker</b>", "store", "Target", "pricePaid", 100, "purchasedOn", today.minusDays(1).toString()));
        saw(a, id, 50);
        alerts.sendDueAlerts(today);
        ArgumentCaptor<BrandedEmail.Rendered> email = ArgumentCaptor.forClass(BrandedEmail.Rendered.class);
        verify(mailer).send(eq(a.email()), anyString(), email.capture());
        assertFalse(email.getValue().html().contains("<b>Speaker</b>"));
        assertTrue(email.getValue().html().contains("&lt;b&gt;Speaker&lt;/b&gt;"));
    }
}

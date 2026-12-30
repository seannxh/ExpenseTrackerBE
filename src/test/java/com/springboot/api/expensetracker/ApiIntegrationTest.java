package com.springboot.api.expensetracker;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** End-to-end API tests against an in-memory H2 database and the real security filter chain. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiIntegrationTest {

    static final String PASSWORD = "Password1";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired com.springboot.api.expensetracker.service.AuthService authService;
    @MockBean EmailSender emailSender;

    // ---------- helpers ----------

    record Session(String email, String access, String refresh) {
    }

    static String uniqueEmail() {
        return "user" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    MockHttpServletRequestBuilder jsonPost(String url, Object body) throws Exception {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    Session signup(String email) throws Exception {
        MvcResult r = mvc.perform(jsonPost("/api/auth/signup",
                        java.util.Map.of("name", "Test User", "email", email, "password", PASSWORD)))
                .andExpect(status().isOk()).andReturn();
        return new Session(email.toLowerCase(), cookie(r, "session"), cookie(r, "refresh"));
    }

    static String cookie(MvcResult r, String name) {
        jakarta.servlet.http.Cookie c = r.getResponse().getCookie(name);
        assertNotNull(c, name + " cookie should be set");
        return c.getValue();
    }

    String bearer(Session s) {
        return "Bearer " + s.access();
    }

    long createExpense(Session s, String title, double amount, String category, String date) throws Exception {
        MvcResult r = mvc.perform(jsonPost("/api/expenses/create",
                        java.util.Map.of("title", title, "amount", amount, "category", category, "date", date))
                        .header("Authorization", bearer(s)))
                .andExpect(status().isCreated()).andReturn();
        return body(r).get("id").asLong();
    }

    // ---------- auth ----------

    @Test
    void googleLoginTakesOverAnAccountWhoseEmailWasNeverVerified() throws Exception {
        String email = uniqueEmail();
        Session squatter = signup(email);

        UserModel owner = authService.handleOAuthLogin(email, "Real Owner", null);
        String ownerToken = authService.startSessionForEmail(owner.getEmail()).sessionId();

        mvc.perform(jsonPost("/api/auth/login", java.util.Map.of("email", email, "password", PASSWORD)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(squatter))).andExpect(status().isUnauthorized());
        mvc.perform(jsonPost("/api/auth/refresh", java.util.Map.of("refreshToken", squatter.refresh())))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + ownerToken)).andExpect(status().isOk());
    }

    @Test
    void googleLoginKeepsAPasswordThatWasSetThroughTheOwnersInbox() throws Exception {
        String email = uniqueEmail();
        signup(email);
        UserModel user = userRepository.findByEmail(email).orElseThrow();
        user.setEmailVerified(true);
        userRepository.save(user);

        authService.handleOAuthLogin(email, "Owner", null);

        mvc.perform(jsonPost("/api/auth/login", java.util.Map.of("email", email, "password", PASSWORD)))
                .andExpect(status().isOk());
    }

    @Test
    void signupPutsTokensInHttpOnlyCookiesAndHashesPassword() throws Exception {
        String email = uniqueEmail();
        MvcResult r = mvc.perform(jsonPost("/api/auth/signup",
                        java.util.Map.of("name", "Jane Doe", "email", email.toUpperCase(), "password", PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email.toLowerCase()))
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn();
        java.util.List<String> setCookies = r.getResponse().getHeaders("Set-Cookie");
        assertTrue(setCookies.stream().anyMatch(c -> c.startsWith("session=") && c.contains("HttpOnly")
                && c.contains("Secure") && c.contains("SameSite=Lax") && c.contains("Path=/api;")));
        assertTrue(setCookies.stream().anyMatch(c -> c.startsWith("refresh=") && c.contains("HttpOnly")
                && c.contains("Path=/api/auth")));

        UserModel stored = userRepository.findByEmail(email.toLowerCase()).orElseThrow();
        assertNotEquals(PASSWORD, stored.getPassword());
        assertTrue(stored.getPassword().startsWith("$2"), "password must be a BCrypt hash");
    }

    @Test
    void emailsAreNormalizedAndUnique() throws Exception {
        String email = uniqueEmail();
        signup(email);
        mvc.perform(jsonPost("/api/auth/signup",
                        java.util.Map.of("name", "Other", "email", "  " + email.toUpperCase() + " ", "password", PASSWORD)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Email is already registered"));

        // Login works regardless of the case the user types.
        mvc.perform(jsonPost("/api/auth/login", java.util.Map.of("email", email.toUpperCase(), "password", PASSWORD)))
                .andExpect(status().isOk());
    }

    @Test
    void validationErrorsUseConsistentJsonShape() throws Exception {
        mvc.perform(jsonPost("/api/auth/signup",
                        java.util.Map.of("name", "A", "email", "not-an-email", "password", "weak")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.fieldErrors.email").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.name").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.password").isNotEmpty());
    }

    @Test
    void malformedJsonDoesNotLeakInternals() throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andReturn();
        String text = r.getResponse().getContentAsString();
        assertFalse(text.contains("Exception"));
        assertFalse(text.contains("at com."));
    }

    @Test
    void wrongPasswordAndUnknownUserGetTheSame401() throws Exception {
        String email = uniqueEmail();
        signup(email);
        String wrong = mvc.perform(jsonPost("/api/auth/login", java.util.Map.of("email", email, "password", "Wrong1234")))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String unknown = mvc.perform(jsonPost("/api/auth/login",
                        java.util.Map.of("email", uniqueEmail(), "password", "Wrong1234")))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        assertEquals(json.readTree(wrong).get("message"), json.readTree(unknown).get("message"));
    }

    @Test
    void accountLocksAfterRepeatedFailuresEvenForTheCorrectPassword() throws Exception {
        String email = uniqueEmail();
        signup(email);
        for (int i = 0; i < 5; i++) {
            mvc.perform(jsonPost("/api/auth/login", java.util.Map.of("email", email, "password", "Wrong1234")))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(jsonPost("/api/auth/login", java.util.Map.of("email", email, "password", PASSWORD)))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void refreshIssuesNewAccessTokenAndRefreshTokenCannotBeUsedAsAccessToken() throws Exception {
        Session s = signup(uniqueEmail());

        // A refresh token must not authenticate API calls.
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + s.refresh()))
                .andExpect(status().isUnauthorized());

        // An access token must not be accepted as a refresh token.
        mvc.perform(jsonPost("/api/auth/refresh", java.util.Map.of("refreshToken", s.access())))
                .andExpect(status().isUnauthorized());

        MvcResult r = mvc.perform(jsonPost("/api/auth/refresh", java.util.Map.of("refreshToken", s.refresh())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").doesNotExist())
                .andReturn();

        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + cookie(r, "session")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(s.email()));
    }

    @Test
    void logoutRevokesTheRefreshToken() throws Exception {
        Session s = signup(uniqueEmail());
        mvc.perform(jsonPost("/api/auth/logout", java.util.Map.of("refreshToken", s.refresh())))
                .andExpect(status().isOk());
        mvc.perform(jsonPost("/api/auth/refresh", java.util.Map.of("refreshToken", s.refresh())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutAllDevicesRevokesEverySession() throws Exception {
        String email = uniqueEmail();
        Session first = signup(email);
        MvcResult second = mvc.perform(jsonPost("/api/auth/login", java.util.Map.of("email", email, "password", PASSWORD)))
                .andExpect(status().isOk()).andReturn();
        String secondRefresh = cookie(second, "refresh");

        mvc.perform(post("/api/auth/logout").header("Authorization", bearer(first))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"allDevices\":true}"))
                .andExpect(status().isOk());

        mvc.perform(jsonPost("/api/auth/refresh", java.util.Map.of("refreshToken", first.refresh())))
                .andExpect(status().isUnauthorized());
        mvc.perform(jsonPost("/api/auth/refresh", java.util.Map.of("refreshToken", secondRefresh)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void meReturnsProfileAndRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        Session s = signup(uniqueEmail());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(s)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Test User"))
                .andExpect(jsonPath("$.email").value(s.email()))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void updateAndDeleteAreNotPublic() throws Exception {
        mvc.perform(put("/api/auth/update").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Hacker\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/auth/delete")).andExpect(status().isUnauthorized());
        mvc.perform(jsonPost("/api/auth/change-password",
                        java.util.Map.of("currentPassword", PASSWORD, "newPassword", "Another123")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void updateChangesNameButPasswordChangeNeedsCurrentPassword() throws Exception {
        Session s = signup(uniqueEmail());
        mvc.perform(put("/api/auth/update").header("Authorization", bearer(s))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"New Name\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(s)))
                .andExpect(jsonPath("$.name").value("New Name"));

        mvc.perform(put("/api/auth/update").header("Authorization", bearer(s))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"Another123\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void changePasswordRequiresCurrentPasswordAndSignsOutEverySession() throws Exception {
        String email = uniqueEmail();
        Session s = signup(email);

        mvc.perform(jsonPost("/api/auth/change-password",
                        java.util.Map.of("currentPassword", "NotMyPassword1", "newPassword", "Another123"))
                        .header("Authorization", bearer(s)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Current password is incorrect"));

        mvc.perform(jsonPost("/api/auth/change-password",
                        java.util.Map.of("currentPassword", PASSWORD, "newPassword", "Another123"))
                        .header("Authorization", bearer(s)))
                .andExpect(status().isOk());

        // The access token used for the change stops working right away, not when it expires.
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(s)))
                .andExpect(status().isUnauthorized());
        mvc.perform(jsonPost("/api/auth/refresh", java.util.Map.of("refreshToken", s.refresh())))
                .andExpect(status().isUnauthorized());
        mvc.perform(jsonPost("/api/auth/login", java.util.Map.of("email", email, "password", "Another123")))
                .andExpect(status().isOk());
        mvc.perform(jsonPost("/api/auth/login", java.util.Map.of("email", email, "password", PASSWORD)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void forgotAndResetPasswordFlowIsSingleUse() throws Exception {
        String email = uniqueEmail();
        Session s = signup(email);

        mvc.perform(jsonPost("/api/auth/forgot-password", java.util.Map.of("email", email.toUpperCase())))
                .andExpect(status().isOk());

        ArgumentCaptor<BrandedEmail.Rendered> mail = ArgumentCaptor.forClass(BrandedEmail.Rendered.class);
        verify(emailSender, timeout(5000)).send(eq(email), anyString(), mail.capture()); // sent in the background
        Matcher m = Pattern.compile("https://app\\.example\\.com/reset-password\\?token=([\\w-]+)")
                .matcher(mail.getValue().text());
        assertTrue(m.find(), "email must contain the frontend reset link");
        String token = m.group(1);

        mvc.perform(jsonPost("/api/auth/reset-password", java.util.Map.of("token", token, "newPassword", "Brandnew123")))
                .andExpect(status().isOk());

        // Single use.
        mvc.perform(jsonPost("/api/auth/reset-password", java.util.Map.of("token", token, "newPassword", "Brandnew456")))
                .andExpect(status().isBadRequest());

        mvc.perform(jsonPost("/api/auth/login", java.util.Map.of("email", email, "password", "Brandnew123")))
                .andExpect(status().isOk());
        // Existing sessions are revoked by a reset.
        mvc.perform(jsonPost("/api/auth/refresh", java.util.Map.of("refreshToken", s.refresh())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void forgotPasswordGivesTheSameAnswerForUnknownEmails() throws Exception {
        mvc.perform(jsonPost("/api/auth/forgot-password", java.util.Map.of("email", uniqueEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void resetWithBogusTokenFails() throws Exception {
        mvc.perform(jsonPost("/api/auth/reset-password", java.util.Map.of("token", "nope", "newPassword", "Brandnew123")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deleteAccountRemovesUserAndTheirExpenses() throws Exception {
        Session s = signup(uniqueEmail());
        createExpense(s, "Lunch", 12.5, "Food", "2025-01-10");
        mvc.perform(delete("/api/auth/delete").header("Authorization", bearer(s))).andExpect(status().isOk());
        assertTrue(userRepository.findByEmail(s.email()).isEmpty());
        // The still-valid access token now maps to no user.
        mvc.perform(get("/api/expenses/myexpense").header("Authorization", bearer(s)))
                .andExpect(status().isUnauthorized());
    }

    // ---------- light or dark mode ----------

    @Test
    void themeStaysEmptyUntilChosenThenFollowsTheAccount() throws Exception {
        Session a = signup(uniqueEmail());
        Session b = signup(uniqueEmail());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.theme").value(org.hamcrest.Matchers.nullValue()));

        assertEquals(200, putUpdate(a, "{\"theme\":\"dark\"}").getResponse().getStatus());
        assertEquals(200, putUpdate(a, "{\"name\":\"New Name\"}").getResponse().getStatus()); // leaves it alone
        assertEquals(400, putUpdate(a, "{\"theme\":\"purple\"}").getResponse().getStatus());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.theme").value("dark"));
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(b)))
                .andExpect(jsonPath("$.theme").value(org.hamcrest.Matchers.nullValue()));
    }

    // ---------- monthly take-home ----------

    MvcResult putUpdate(Session s, String jsonBody) throws Exception {
        return mvc.perform(put("/api/auth/update").header("Authorization", bearer(s))
                .contentType(MediaType.APPLICATION_JSON).content(jsonBody)).andReturn();
    }

    @Test
    void monthlyTakeHomeCanBeSetReadClearedAndIsPerUser() throws Exception {
        Session a = signup(uniqueEmail());
        Session b = signup(uniqueEmail());

        mvc.perform(get("/api/auth/me").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.monthlyTakeHome").value(org.hamcrest.Matchers.nullValue()));

        assertEquals(200, putUpdate(a, "{\"monthlyTakeHome\":4250.5}").getResponse().getStatus());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.monthlyTakeHome").value(4250.5));
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(b)))
                .andExpect(jsonPath("$.monthlyTakeHome").value(org.hamcrest.Matchers.nullValue()));

        // Name-only update leaves it alone; take-home-only update leaves the name alone.
        assertEquals(200, putUpdate(a, "{\"name\":\"Renamed User\"}").getResponse().getStatus());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.monthlyTakeHome").value(4250.5))
                .andExpect(jsonPath("$.name").value("Renamed User"));

        // 0 clears, and so does an explicit null.
        assertEquals(200, putUpdate(a, "{\"monthlyTakeHome\":0}").getResponse().getStatus());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.monthlyTakeHome").value(org.hamcrest.Matchers.nullValue()));
        putUpdate(a, "{\"monthlyTakeHome\":100}");
        assertEquals(200, putUpdate(a, "{\"monthlyTakeHome\":null}").getResponse().getStatus());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.monthlyTakeHome").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void monthlyTakeHomeRejectsInvalidValues() throws Exception {
        Session a = signup(uniqueEmail());
        for (String bad : new String[]{"-1", "10000000.01", "12.345", "99999999999"}) {
            MvcResult r = putUpdate(a, "{\"monthlyTakeHome\":" + bad + "}");
            assertEquals(400, r.getResponse().getStatus(), bad);
            assertTrue(body(r).get("fieldErrors").has("monthlyTakeHome"), bad);
        }
        MvcResult r = putUpdate(a, "{\"monthlyTakeHome\":\"abc\"}");
        assertEquals(400, r.getResponse().getStatus());
        assertEquals(200, putUpdate(a, "{\"monthlyTakeHome\":10000000}").getResponse().getStatus());
    }

    @Test
    void monthlyTakeHomeRequiresAuthentication() throws Exception {
        mvc.perform(put("/api/auth/update").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"monthlyTakeHome\":1000}"))
                .andExpect(status().isUnauthorized());
    }

    // ---------- expenses ----------

    @Test
    void expensesRequireAuthentication() throws Exception {
        mvc.perform(get("/api/expenses/myexpense")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/expenses/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/expenses/export")).andExpect(status().isUnauthorized());
    }

    @Test
    void usersCannotReadUpdateOrDeleteEachOthersExpenses() throws Exception {
        Session alice = signup(uniqueEmail());
        Session bob = signup(uniqueEmail());
        long id = createExpense(alice, "Alice rent", 900, "Rent", "2025-02-01");

        mvc.perform(get("/api/expenses/" + id).header("Authorization", bearer(bob))).andExpect(status().isNotFound());
        mvc.perform(put("/api/expenses/" + id).header("Authorization", bearer(bob))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"x\",\"amount\":1,\"category\":\"Food\",\"date\":\"2025-02-01\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/expenses/" + id).header("Authorization", bearer(bob))).andExpect(status().isNotFound());
        mvc.perform(get("/api/expenses/myexpense").header("Authorization", bearer(bob)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        mvc.perform(get("/api/expenses/" + id).header("Authorization", bearer(alice)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Alice rent"));
    }

    @Test
    void createIgnoresClientSuppliedIdAndOwner() throws Exception {
        Session alice = signup(uniqueEmail());
        Session bob = signup(uniqueEmail());
        long aliceId = createExpense(alice, "Alice only", 50, "Food", "2025-03-01");

        // Bob tries to overwrite Alice's row by posting her id.
        MvcResult r = mvc.perform(post("/api/expenses/create").header("Authorization", bearer(bob))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":" + aliceId + ",\"title\":\"Hijack\",\"amount\":1,\"category\":\"Food\","
                                + "\"date\":\"2025-03-02\",\"user\":{\"id\":1}}"))
                .andExpect(status().isCreated()).andReturn();
        assertNotEquals(aliceId, body(r).get("id").asLong());

        mvc.perform(get("/api/expenses/" + aliceId).header("Authorization", bearer(alice)))
                .andExpect(jsonPath("$.title").value("Alice only"));
        // Response does not leak the owner.
        assertFalse(body(r).has("user"));
    }

    @Test
    void expenseValidationRejectsBadInput() throws Exception {
        Session s = signup(uniqueEmail());
        mvc.perform(post("/api/expenses/create").header("Authorization", bearer(s))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\",\"amount\":-5,\"category\":\"Food\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.title").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.amount").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.date").isNotEmpty());

        mvc.perform(post("/api/expenses/create").header("Authorization", bearer(s))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"x\",\"amount\":5,\"category\":\"Nonsense\",\"date\":\"2025-01-01\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid category: Nonsense"));
    }

    @Test
    void myexpenseFiltersSortsAndStaysAPlainArrayWithoutPageParams() throws Exception {
        Session s = signup(uniqueEmail());
        createExpense(s, "Coffee beans", 10, "Groceries", "2025-01-05");
        createExpense(s, "Rent January", 1000, "Rent", "2025-01-01");
        createExpense(s, "Movie night", 25, "Entertainment", "2025-02-10");

        mvc.perform(get("/api/expenses/myexpense").header("Authorization", bearer(s)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].title").value("Movie night")); // newest first by default

        mvc.perform(get("/api/expenses/myexpense").param("sort", "asc").header("Authorization", bearer(s)))
                .andExpect(jsonPath("$[0].title").value("Rent January"));

        mvc.perform(get("/api/expenses/myexpense").param("startDate", "2025-01-01").param("endDate", "2025-01-31")
                        .header("Authorization", bearer(s)))
                .andExpect(jsonPath("$.length()").value(2));

        mvc.perform(get("/api/expenses/myexpense").param("search", "MOVIE").header("Authorization", bearer(s)))
                .andExpect(jsonPath("$.length()").value(1));

        mvc.perform(get("/api/expenses/myexpense").param("search", "rent").header("Authorization", bearer(s)))
                .andExpect(jsonPath("$.length()").value(1)); // matches title or category, not duplicated
    }

    @Test
    void myexpensePaginatesOnlyWhenAskedTo() throws Exception {
        Session s = signup(uniqueEmail());
        for (int i = 1; i <= 5; i++) {
            createExpense(s, "Item " + i, i, "Other", "2025-04-0" + i);
        }
        mvc.perform(get("/api/expenses/myexpense").param("page", "0").param("size", "2").header("Authorization", bearer(s)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.content[0].title").value("Item 5"));
        mvc.perform(get("/api/expenses/myexpense").param("page", "2").param("size", "2").header("Authorization", bearer(s)))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.last").value(true));
    }

    @Test
    void summaryByCategoryAndDashboard() throws Exception {
        Session s = signup(uniqueEmail());
        createExpense(s, "Prev month food", 100, "Food", "2025-01-15");
        createExpense(s, "Food 1", 50, "Food", "2025-02-03");
        createExpense(s, "Food 2", 30, "Food", "2025-02-20");
        createExpense(s, "Rent", 120, "Rent", "2025-03-01");

        mvc.perform(get("/api/expenses/summary-by-category").param("startDate", "2025-02-01").param("endDate", "2025-03-31")
                        .header("Authorization", bearer(s)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].category").value("Rent"))
                .andExpect(jsonPath("$[0].total").value(120.0))
                .andExpect(jsonPath("$[1].category").value("Food"))
                .andExpect(jsonPath("$[1].total").value(80.0));

        // Range Feb 1 - Mar 31 (59 days); previous period is the 59 days before, covering January.
        mvc.perform(get("/api/expenses/dashboard").param("startDate", "2025-02-01").param("endDate", "2025-03-31")
                        .header("Authorization", bearer(s)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSpent").value(200.0))
                .andExpect(jsonPath("$.expenseCount").value(3))
                .andExpect(jsonPath("$.byCategory[0].category").value("Rent"))
                .andExpect(jsonPath("$.byCategory[0].percentage").value(60.0))
                .andExpect(jsonPath("$.monthly.length()").value(2))
                .andExpect(jsonPath("$.monthly[0].month").value("2025-02"))
                .andExpect(jsonPath("$.monthly[0].total").value(80.0))
                .andExpect(jsonPath("$.monthly[1].total").value(120.0))
                .andExpect(jsonPath("$.previousPeriod.totalSpent").value(100.0))
                .andExpect(jsonPath("$.previousPeriod.changeAmount").value(100.0))
                .andExpect(jsonPath("$.previousPeriod.changePercent").value(100.0));
    }

    @Test
    void refundsComeOffTheirCategory_andAreNotCountedAsPurchases() throws Exception {
        Session s = signup(uniqueEmail());
        createExpense(s, "Shoes", 120, "Clothing", "2025-04-02");
        createExpense(s, "Groceries", 60, "Groceries", "2025-04-05");
        String refund = mvc.perform(post("/api/expenses/create").header("Authorization", bearer(s))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Shoes returned\",\"amount\":120,\"category\":\"Clothing\","
                                + "\"date\":\"2025-04-09\",\"kind\":\"REFUND\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("REFUND"))
                .andExpect(jsonPath("$.amount").value(120.0))
                .andReturn().getResponse().getContentAsString();
        long refundId = json.readTree(refund).get("id").asLong();

        mvc.perform(get("/api/expenses/dashboard").param("startDate", "2025-04-01").param("endDate", "2025-04-30")
                        .header("Authorization", bearer(s)))
                .andExpect(jsonPath("$.totalSpent").value(60.0))
                .andExpect(jsonPath("$.expenseCount").value(2))
                .andExpect(jsonPath("$.monthly[0].total").value(60.0));

        // An edit that leaves the kind out, as older clients do, keeps it a refund.
        mvc.perform(put("/api/expenses/" + refundId).header("Authorization", bearer(s)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Shoes returned\",\"amount\":100,\"category\":\"Clothing\",\"date\":\"2025-04-09\"}"))
                .andExpect(jsonPath("$.kind").value("REFUND"));
        mvc.perform(get("/api/expenses/export").header("Authorization", bearer(s)))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("-100.00")));
        mvc.perform(get("/api/expenses/myexpense").header("Authorization", bearer(s)))
                .andExpect(jsonPath("$[?(@.title == 'Groceries')].kind").value("EXPENSE"));
    }

    @Test
    void incomeIsMoneyReceived_neverSpending_andUsesItsOwnSources() throws Exception {
        Session s = signup(uniqueEmail());
        createExpense(s, "Groceries", 60, "Groceries", "2025-06-05");
        mvc.perform(post("/api/expenses/create").header("Authorization", bearer(s)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Acme payroll\",\"amount\":2400,\"category\":\"paycheck\","
                                + "\"date\":\"2025-06-15\",\"kind\":\"INCOME\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("INCOME"))
                .andExpect(jsonPath("$.category").value("Paycheck"));

        // Spending categories are for spending, income sources for income.
        mvc.perform(post("/api/expenses/create").header("Authorization", bearer(s)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Odd\",\"amount\":5,\"category\":\"Groceries\",\"date\":\"2025-06-15\",\"kind\":\"INCOME\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/expenses/create").header("Authorization", bearer(s)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Odd\",\"amount\":5,\"category\":\"Paycheck\",\"date\":\"2025-06-15\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/api/expenses/dashboard").param("startDate", "2025-06-01").param("endDate", "2025-06-30")
                        .header("Authorization", bearer(s)))
                .andExpect(jsonPath("$.totalSpent").value(60.0))
                .andExpect(jsonPath("$.totalIncome").value(2400.0))
                .andExpect(jsonPath("$.expenseCount").value(1))
                .andExpect(jsonPath("$.byCategory.length()").value(1));
    }

    @Test
    void dashboardRejectsInvalidRanges() throws Exception {
        Session s = signup(uniqueEmail());
        mvc.perform(get("/api/expenses/dashboard").param("startDate", "2025-03-01").param("endDate", "2025-01-01")
                        .header("Authorization", bearer(s)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/expenses/dashboard").param("startDate", "2025-03-01").header("Authorization", bearer(s)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/expenses/dashboard").header("Authorization", bearer(s)))
                .andExpect(status().isOk()); // defaults to the current month
    }

    @Test
    void csvExportIsScopedToUserAndNeutralisesFormulas() throws Exception {
        Session s = signup(uniqueEmail());
        Session other = signup(uniqueEmail());
        createExpense(s, "=HYPERLINK(\"http://evil\")", 9.5, "Food", "2025-05-01");
        createExpense(s, "Plain, with comma", 3, "Other", "2025-05-02");
        createExpense(other, "Not mine", 1, "Other", "2025-05-02");

        MvcResult r = mvc.perform(get("/api/expenses/export").header("Authorization", bearer(s)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("expenses.csv")))
                .andReturn();
        String csv = r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(csv.contains("Date,Title,Category,Amount"));
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"http://evil\"\")\""), csv);
        assertTrue(csv.contains("\"Plain, with comma\""));
        assertFalse(csv.contains("Not mine"));
        assertTrue(csv.contains("9.50"));
    }

    // ---------- platform ----------

    @Test
    void corsAllowsConfiguredOriginsOnly() throws Exception {
        mvc.perform(options("/api/expenses/myexpense")
                        .header("Origin", "https://app.example.com")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "authorization"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://app.example.com"));

        mvc.perform(options("/api/expenses/myexpense")
                        .header("Origin", "https://evil.example.org")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }

    @Test
    void healthEndpointsArePublicAndOtherActuatorEndpointsAreNot() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void swaggerUiStillServes() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
    }

    @Test
    void unexpectedPathsReturnTheStandardErrorBody() throws Exception {
        Session s = signup(uniqueEmail());
        mvc.perform(get("/api/does-not-exist").header("Authorization", bearer(s)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.fieldErrors").exists());
        mvc.perform(get("/api/expenses/not-a-number").header("Authorization", bearer(s)))
                .andExpect(status().isBadRequest());
    }
}

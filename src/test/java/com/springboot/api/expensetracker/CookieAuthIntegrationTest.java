package com.springboot.api.expensetracker;

import tools.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.mail.EmailSender;
import com.springboot.api.expensetracker.model.RefreshToken;
import com.springboot.api.expensetracker.repository.RefreshTokenRepository;
import com.springboot.api.expensetracker.security.OAuthLoginCodes;
import com.springboot.api.expensetracker.security.SessionService;
import com.springboot.api.expensetracker.security.TokenHasher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** How a browser signs in: HttpOnly cookies for the tokens, and a CSRF token for anything that changes data. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
// Its own in-memory database, so its context never hands out ids that clash with the other test classes.
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:cookieauth;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
class CookieAuthIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired OAuthLoginCodes oauthCodes;
    @Autowired RefreshTokenRepository refreshTokens;
    @MockitoBean EmailSender emailSender;

    record Browser(Cookie access, Cookie refresh) {
        Cookie[] cookies() {
            return new Cookie[]{access, refresh};
        }
    }

    private MockHttpServletRequestBuilder jsonPost(String url, Object body) throws Exception {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private Browser signUp(String email) throws Exception {
        MvcResult r = mvc.perform(jsonPost("/api/auth/signup",
                        Map.of("name", "Browser User", "email", email, "password", "Password1")))
                .andExpect(status().isOk()).andReturn();
        return new Browser(r.getResponse().getCookie("session"), r.getResponse().getCookie("refresh"));
    }

    /** What the frontend does before its first change: fetch the CSRF cookie and copy it into the header. */
    private Cookie csrfCookie() throws Exception {
        MvcResult r = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        Cookie c = r.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(c);
        assertFalse(c.isHttpOnly(), "the frontend has to be able to read the CSRF cookie");
        return c;
    }

    private static String email() {
        return "cookie" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    @Test
    void theAccessCookieSignsRequestsIn() throws Exception {
        String email = email();
        Browser b = signUp(email);
        assertTrue(b.access().isHttpOnly());
        assertTrue(b.refresh().isHttpOnly());

        mvc.perform(get("/api/auth/me").cookie(b.access()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void changesSignedInByCookieNeedTheCsrfToken() throws Exception {
        Browser b = signUp(email());
        Map<String, Object> expense = Map.of("title", "Coffee", "amount", 4.5, "category", "Dining Out", "date", "2026-01-02");

        // A forged request from another site would carry the cookie but not the header.
        mvc.perform(jsonPost("/api/expenses/create", expense).cookie(b.access()))
                .andExpect(status().isForbidden());

        Cookie csrf = csrfCookie();
        mvc.perform(jsonPost("/api/expenses/create", expense).cookie(b.access(), csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isCreated());

        // A wrong header value is refused too.
        mvc.perform(jsonPost("/api/expenses/create", expense).cookie(b.access(), csrf)
                        .header("X-XSRF-TOKEN", "not-the-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void cookiesLastTwoHoursAndThirtyDays() throws Exception {
        Browser b = signUp(email());
        assertEquals(2 * 60 * 60, b.access().getMaxAge());
        assertEquals("/api", b.access().getPath());
        assertEquals(30 * 24 * 60 * 60, b.refresh().getMaxAge());
        assertEquals("/api/auth", b.refresh().getPath());
    }

    @Test
    void refreshSwapsBothIdsAndLogoutEndsTheSession() throws Exception {
        Browser b = signUp(email());
        Cookie csrf = csrfCookie();

        MvcResult refreshed = mvc.perform(post("/api/auth/refresh").cookie(b.refresh(), csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").doesNotExist())
                .andReturn();
        Cookie newSession = refreshed.getResponse().getCookie("session");
        Cookie newRefresh = refreshed.getResponse().getCookie("refresh");
        assertNotEquals(b.refresh().getValue(), newRefresh.getValue(), "the refresh ID is rotated");
        mvc.perform(get("/api/auth/me").cookie(newSession)).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").cookie(b.access())).andExpect(status().isUnauthorized());

        MvcResult out = mvc.perform(post("/api/auth/logout").cookie(newSession, newRefresh, csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isOk()).andReturn();
        assertEquals(0, out.getResponse().getCookie("session").getMaxAge(), "logout deletes the cookies");
        assertEquals(0, out.getResponse().getCookie("refresh").getMaxAge());

        mvc.perform(get("/api/auth/me").cookie(newSession)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").cookie(newRefresh, csrf).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aRefreshWhoseAnswerGotLostCanBeSentAgain() throws Exception {
        Browser b = signUp(email());
        Cookie csrf = csrfCookie();
        // The server swaps the IDs, but the answer never reaches the browser (it timed out while the server woke up).
        mvc.perform(post("/api/auth/refresh").cookie(b.refresh(), csrf).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isOk());

        // The browser still has the old refresh ID and tries again: it gets a working pair, not a sign-out.
        MvcResult retried = mvc.perform(post("/api/auth/refresh").cookie(b.refresh(), csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isOk()).andReturn();
        Cookie session = retried.getResponse().getCookie("session");
        Cookie refresh = retried.getResponse().getCookie("refresh");
        mvc.perform(get("/api/auth/me").cookie(session)).andExpect(status().isOk());
        mvc.perform(post("/api/auth/refresh").cookie(refresh, csrf).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isOk());

        // Once the IDs have moved on past the lost one, the old ID gets nothing.
        mvc.perform(post("/api/auth/refresh").cookie(b.refresh(), csrf).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void reusingAnOldRefreshIdEndsEverySession() throws Exception {
        Browser b = signUp(email());
        Cookie csrf = csrfCookie();
        MvcResult refreshed = mvc.perform(post("/api/auth/refresh").cookie(b.refresh(), csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isOk()).andReturn();
        Cookie newSession = refreshed.getResponse().getCookie("session");
        Cookie newRefresh = refreshed.getResponse().getCookie("refresh");

        // Later, the old refresh ID coming back means someone else has a copy of it.
        RefreshToken old = refreshTokens.findByTokenHash(TokenHasher.sha256(b.refresh().getValue())).orElseThrow();
        old.setRotatedAt(Instant.now().minus(SessionService.REPLAY_WINDOW).minusSeconds(60));
        refreshTokens.save(old);
        mvc.perform(post("/api/auth/refresh").cookie(b.refresh(), csrf).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").cookie(newSession)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").cookie(newRefresh, csrf).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void changingThePasswordDeletesTheCookies() throws Exception {
        Browser b = signUp(email());
        Cookie csrf = csrfCookie();
        MvcResult r = mvc.perform(jsonPost("/api/auth/change-password",
                                Map.of("currentPassword", "Password1", "newPassword", "Another123"))
                        .cookie(b.access(), csrf).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isOk()).andReturn();
        assertEquals(0, r.getResponse().getCookie("session").getMaxAge());
        mvc.perform(get("/api/auth/me").cookie(b.access())).andExpect(status().isUnauthorized());
    }

    @Test
    void aGoogleSignInCodeWorksOnceAndSetsCookies() throws Exception {
        String email = email();
        signUp(email);
        String code = oauthCodes.issue(email);

        MvcResult r = mvc.perform(jsonPost("/api/auth/oauth/exchange", Map.of("code", code)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andReturn();
        mvc.perform(get("/api/auth/me").cookie(r.getResponse().getCookie("session"))).andExpect(status().isOk());

        mvc.perform(jsonPost("/api/auth/oauth/exchange", Map.of("code", code)))
                .andExpect(status().isUnauthorized());
        mvc.perform(jsonPost("/api/auth/oauth/exchange", Map.of("code", "made-up")))
                .andExpect(status().isUnauthorized());
    }
}

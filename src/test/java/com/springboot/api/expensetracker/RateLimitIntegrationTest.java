package com.springboot.api.expensetracker;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.security.rate-limit.auth-per-minute=3",
        "spring.datasource.url=jdbc:h2:mem:ratelimittest;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RateLimitIntegrationTest {

    @Autowired MockMvc mvc;

    @Test
    void loginIsThrottledPerClientAfterTheLimit() throws Exception {
        String body = "{\"email\":\"nobody@example.com\",\"password\":\"Whatever1\"}";
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429));
    }

    private int loginFrom(String forwardedFor) throws Exception {
        return mvc.perform(post("/api/auth/login").header("X-Forwarded-For", forwardedFor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody@example.com\",\"password\":\"Whatever1\"}"))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void inventedForwardedAddressesDoNotResetTheLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            org.junit.jupiter.api.Assertions.assertEquals(401, loginFrom("198.51.100." + i + ", 203.0.113.7, 10.0.0.4"));
        }
        org.junit.jupiter.api.Assertions.assertEquals(429, loginFrom("198.51.100.99, 203.0.113.7, 10.0.0.4"));
        // A genuinely different client still has its own allowance.
        org.junit.jupiter.api.Assertions.assertEquals(401, loginFrom("203.0.113.8, 10.0.0.4"));
    }
}

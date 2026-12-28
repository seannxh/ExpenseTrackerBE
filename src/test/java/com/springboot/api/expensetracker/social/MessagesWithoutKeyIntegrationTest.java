package com.springboot.api.expensetracker.social;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Without MESSAGE_KEY the server refuses to send, rather than quietly saving plain text. This needs its own Spring
 * context, so it also gets its own in-memory database: sharing the default one would let this context's
 * create-drop wipe tables that other test classes are using.
 */
@SpringBootTest(properties = {
        "app.social.message-key=",
        "spring.datasource.url=jdbc:h2:mem:messages_without_key;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MessagesWithoutKeyIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private String[] signUp(String name) throws Exception {
        String body = json.writeValueAsString(Map.of("name", name, "email", "k" + UUID.randomUUID() + "@example.com", "password", "Password1"));
        String bearer = "Bearer " + mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getCookie("session").getValue();
        String username = json.readTree(mvc.perform(get("/api/profile").header("Authorization", bearer))
                .andReturn().getResponse().getContentAsString()).get("username").asText();
        return new String[]{bearer, username};
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder r, String bearer, Object body) throws Exception {
        r.header("Authorization", bearer);
        return body == null ? r : r.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    @Test
    void sendingIsRefusedUntilTheKeyIsSet() throws Exception {
        String[] a = signUp("Kai Nokey");
        String[] b = signUp("Lu Nokey");
        mvc.perform(as(post("/api/friends/requests"), a[0], Map.of("username", b[1]))).andExpect(status().isOk());
        JsonNode inbox = json.readTree(mvc.perform(as(get("/api/friends/requests"), b[0], null)).andReturn().getResponse().getContentAsString());
        mvc.perform(as(post("/api/friends/requests/" + inbox.get("incoming").get(0).get("requestId").asLong() + "/accept"), b[0], null))
                .andExpect(status().isOk());

        String error = mvc.perform(as(post("/api/messages"), a[0], Map.of("to", b[1], "body", "hi")))
                .andExpect(status().isServiceUnavailable()).andReturn().getResponse().getContentAsString();
        assertEquals("Messages aren't set up on this server yet.", json.readTree(error).get("message").asText());
    }
}

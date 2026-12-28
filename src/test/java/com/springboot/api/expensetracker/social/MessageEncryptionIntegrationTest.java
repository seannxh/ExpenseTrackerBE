package com.springboot.api.expensetracker.social;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The database only ever holds sealed message text, while the app still shows plain text to the two friends. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MessageEncryptionIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserProfileRepository profiles;
    @Autowired ConversationRepository conversations;
    @Autowired DirectMessageRepository messages;
    @Autowired UserRepository users;

    private record Person(String bearer, String username) {
    }

    private Person signUp(String name) throws Exception {
        String email = "e" + UUID.randomUUID() + "@example.com";
        String body = json.writeValueAsString(Map.of("name", name, "email", email, "password", "Password1"));
        String session = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("session").getValue();
        String bearer = "Bearer " + session;
        String username = read(send(get("/api/profile"), bearer, null)).get("username").asText();
        return new Person(bearer, username);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String bearer, Object body) throws Exception {
        request.header("Authorization", bearer);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private JsonNode read(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private void befriend(Person a, Person b) throws Exception {
        send(post("/api/friends/requests"), a.bearer, Map.of("username", b.username)).andExpect(status().isOk());
        long id = read(send(get("/api/friends/requests"), b.bearer, null)).get("incoming").get(0).get("requestId").asLong();
        send(post("/api/friends/requests/" + id + "/accept"), b.bearer, null).andExpect(status().isOk());
    }

    @Test
    void theDatabaseHoldsOnlyCiphertext() throws Exception {
        Person a = signUp("Enzo Enc");
        Person b = signUp("Faye Enc");
        befriend(a, b);
        String secret = "my door code is 4417, don't tell anyone";
        long id = read(send(post("/api/messages"), a.bearer, Map.of("to", b.username, "body", secret))
                .andExpect(status().isOk())).get("id").asLong();

        Map<String, Object> row = jdbc.queryForMap("select body, sealed_body from direct_messages where id = ?", id);
        assertNull(row.get("BODY"), "no plain text column is written");
        String sealed = (String) row.get("SEALED_BODY");
        assertTrue(sealed.startsWith("v1:"));
        assertFalse(sealed.contains("4417"));
        assertFalse(sealed.contains("door code"));
        // Nothing in the whole table holds the text.
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from direct_messages where body like '%4417%' or sealed_body like '%4417%'", Integer.class));

        JsonNode chat = read(send(get("/api/messages/with/" + a.username), b.bearer, null));
        assertEquals(secret, chat.get("messages").get(0).get("body").asText());
        JsonNode list = read(send(get("/api/messages"), b.bearer, null));
        assertEquals(secret, list.get(0).get("preview").asText());
    }

    @Test
    void messagesSavedBeforeEncryptionStillShow() throws Exception {
        Person a = signUp("Gia Legacy");
        Person b = signUp("Hal Legacy");
        befriend(a, b);
        read(send(post("/api/messages"), a.bearer, Map.of("to", b.username, "body", "first sealed one")));
        Long aId = profiles.findByUsername(a.username).orElseThrow().getUserId();
        Long bId = profiles.findByUsername(b.username).orElseThrow().getUserId();
        Conversation c = conversations.findByLowUserIdAndHighUserId(Math.min(aId, bId), Math.max(aId, bId)).orElseThrow();

        DirectMessage old = new DirectMessage();
        old.setConversation(c);
        old.setConversationId(c.getId());
        old.setSender(users.getReferenceById(aId));
        old.setSenderId(aId);
        old.setBody("an old plain one");
        old.setCreatedAt(Instant.now());
        messages.saveAndFlush(old);

        JsonNode chat = read(send(get("/api/messages/with/" + a.username), b.bearer, null));
        assertEquals("first sealed one", chat.get("messages").get(0).get("body").asText());
        assertEquals("an old plain one", chat.get("messages").get(1).get("body").asText());
    }

    @Test
    void aDamagedMessageShowsANoteInsteadOfBreakingTheChat() throws Exception {
        Person a = signUp("Ivy Damage");
        Person b = signUp("Jon Damage");
        befriend(a, b);
        long bad = read(send(post("/api/messages"), a.bearer, Map.of("to", b.username, "body", "one"))).get("id").asLong();
        read(send(post("/api/messages"), a.bearer, Map.of("to", b.username, "body", "two")));
        // Pretend someone copied another chat's sealed text into this row.
        String other = new MessageCipher("test-only-message-key-test-only-message-key").seal("injected", 999_999, 1);
        jdbc.update("update direct_messages set sealed_body = ? where id = ?", other, bad);

        JsonNode chat = read(send(get("/api/messages/with/" + a.username), b.bearer, null).andExpect(status().isOk()));
        assertEquals(MessageService.UNREADABLE, chat.get("messages").get(0).get("body").asText());
        assertEquals("two", chat.get("messages").get(1).get("body").asText());
    }
}

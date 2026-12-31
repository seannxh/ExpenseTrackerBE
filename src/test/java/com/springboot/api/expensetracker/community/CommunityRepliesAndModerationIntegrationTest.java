package com.springboot.api.expensetracker.community;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.agent.llm.ChatCompletion;
import com.springboot.api.expensetracker.agent.llm.ChatCompletionClient;
import com.springboot.api.expensetracker.agent.llm.LlmException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Replies, photos, video links, the moderation agent and the review queue. Only the LLM is scripted. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CommunityRepliesAndModerationIntegrationTest {

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 2};

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean ChatCompletionClient llm;

    @BeforeEach
    void allowByDefault() {
        when(llm.isConfigured()).thenReturn(true);
        verdict("allow");
    }

    private void verdict(String v) {
        when(llm.complete(anyString(), anyList(), anyList())).thenReturn(
                new ChatCompletion("{\"verdict\":\"" + v + "\",\"rule\":\"spam\",\"reason\":\"test reason\"}", List.of(), Map.of()));
    }

    private String signUp(String name, String email) throws Exception {
        String body = json.writeValueAsString(Map.of("name", name, "email", email, "password", "Password1"));
        String r = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("session").getValue();
        return "Bearer " + r;
    }

    private String signUp(String name) throws Exception {
        return signUp(name, "c" + UUID.randomUUID() + "@example.com");
    }

    /** The test config names reviewer@example.com; sign it up once per context. */
    private String reviewer() throws Exception {
        String body = json.writeValueAsString(Map.of("email", "reviewer@example.com", "password", "Password1"));
        var r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        if (r.getResponse().getStatus() == 200) {
            return "Bearer " + r.getResponse().getCookie("session").getValue();
        }
        return signUp("Rae Reviewer", "reviewer@example.com");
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

    private static Map<String, Object> deal(String title) {
        Map<String, Object> d = new HashMap<>();
        d.put("title", title);
        d.put("category", "Groceries");
        d.put("store", "H-E-B");
        d.put("channel", "IN_STORE");
        return d;
    }

    private JsonNode create(String bearer, Map<String, Object> deal) throws Exception {
        return read(send(post("/api/deals"), bearer, deal).andExpect(status().isOk()));
    }

    @Test
    void repliesThreadUnderAPostAndKeepTheCount() throws Exception {
        String author = signUp("Ana");
        String replier = signUp("Ben");
        long id = create(author, deal("Milk $2")).get("id").asLong();

        JsonNode c = read(send(post("/api/deals/" + id + "/comments"), replier, Map.of("body", "Still on today?")).andExpect(status().isOk()));
        assertTrue(c.get("authorUsername").asString().startsWith("ben"), "replies show the @username");
        send(post("/api/deals/" + id + "/comments"), author, Map.of("body", "Yes, until Sunday")).andExpect(status().isOk());
        send(post("/api/deals/" + id + "/comments"), author, Map.of("body", " ")).andExpect(status().isBadRequest());

        JsonNode thread = read(send(get("/api/deals/" + id + "/comments"), replier, null).andExpect(status().isOk()));
        assertEquals(2, thread.size());
        assertEquals("Still on today?", thread.get(0).get("body").asString());
        assertEquals(2, read(send(get("/api/deals/" + id), replier, null)).get("commentCount").asInt());

        send(delete("/api/deals/comments/" + c.get("id").asLong()), author, null).andExpect(status().isNotFound());
        send(delete("/api/deals/comments/" + c.get("id").asLong()), replier, null).andExpect(status().isOk());
        assertEquals(1, read(send(get("/api/deals/" + id), replier, null)).get("commentCount").asInt());

        // Blocking a replier hides their replies too.
        long theirs = read(send(post("/api/deals/" + id + "/comments"), replier, Map.of("body", "Thanks!"))).get("id").asLong();
        send(post("/api/deals/comments/" + theirs + "/block-author"), author, null).andExpect(status().isOk());
        for (JsonNode n : read(send(get("/api/deals/" + id + "/comments"), author, null))) {
            assertNotEquals(theirs, n.get("id").asLong());
        }
    }

    @Test
    void photosAndVideoLinks() throws Exception {
        String author = signUp("Pia");
        String other = signUp("Oz");
        Map<String, Object> d = deal("Video deal");
        d.put("videoUrl", "https://evil.example.com/watch");
        send(post("/api/deals"), author, d).andExpect(status().isBadRequest());
        d.put("videoUrl", "https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        JsonNode created = create(author, d);
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", created.get("videoUrl").asString());
        long id = created.get("id").asLong();

        MockMultipartFile photo = new MockMultipartFile("image", "deal.jpg", "image/jpeg", JPEG);
        mvc.perform(multipart("/api/deals/" + id + "/image").file(photo).header("Authorization", other)).andExpect(status().isNotFound());
        MockMultipartFile notImage = new MockMultipartFile("image", "x.jpg", "image/jpeg", "hello world, not a photo".getBytes());
        mvc.perform(multipart("/api/deals/" + id + "/image").file(notImage).header("Authorization", author)).andExpect(status().isBadRequest());
        JsonNode withPhoto = json.readTree(mvc.perform(multipart("/api/deals/" + id + "/image").file(photo).header("Authorization", author))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertTrue(withPhoto.get("hasImage").asBoolean());

        byte[] served = mvc.perform(get("/api/deals/" + id + "/image").header("Authorization", other))
                .andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"))
                .andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(JPEG, served);
        mvc.perform(get("/api/deals/" + id + "/image")).andExpect(status().isUnauthorized());

        send(delete("/api/deals/" + id + "/image"), author, null).andExpect(status().isOk());
        assertFalse(read(send(get("/api/deals/" + id), author, null)).get("hasImage").asBoolean());
    }

    @Test
    void agentHoldsOrRemovesAndAReviewerDecides() throws Exception {
        String author = signUp("Sam");
        String other = signUp("Tia");
        String rev = reviewer();

        verdict("hold");
        JsonNode held = create(author, deal("Send me $50 for a coupon"));
        assertEquals("UNDER_REVIEW", held.get("status").asString());
        send(get("/api/deals/" + held.get("id").asLong()), other, null).andExpect(status().isNotFound());

        verdict("remove");
        JsonNode removed = create(author, deal("Buy followers cheap"));
        assertEquals("REMOVED", removed.get("status").asString());

        // A model outage holds the post rather than publishing it.
        when(llm.complete(anyString(), anyList(), anyList())).thenThrow(new LlmException(LlmException.Reason.UNAVAILABLE, "down", null));
        assertEquals("UNDER_REVIEW", create(author, deal("Normal deal")).get("status").asString());

        send(get("/api/deals/review/queue"), other, null).andExpect(status().isForbidden());
        assertFalse(read(send(get("/api/deals/review/access"), other, null)).get("reviewer").asBoolean());
        assertTrue(read(send(get("/api/deals/review/access"), rev, null)).get("reviewer").asBoolean());

        JsonNode queue = read(send(get("/api/deals/review/queue"), rev, null).andExpect(status().isOk()));
        boolean found = false;
        for (JsonNode item : queue) {
            if (item.get("type").asString().equals("POST") && item.get("id").asLong() == held.get("id").asLong()) {
                found = true;
                assertEquals("test reason", item.get("reason").asString());
                assertEquals("Sam", item.get("authorName").asString());
            }
        }
        assertTrue(found);

        send(post("/api/deals/review/posts/" + held.get("id").asLong()), other, Map.of("action", "RESTORE")).andExpect(status().isForbidden());
        send(post("/api/deals/review/posts/" + held.get("id").asLong()), rev, Map.of("action", "RESTORE")).andExpect(status().isOk());
        send(get("/api/deals/" + held.get("id").asLong()), other, null).andExpect(status().isOk());
    }

    @Test
    void heldRepliesShowOnlyToTheirAuthorUntilRestored() throws Exception {
        String author = signUp("Uma");
        String replier = signUp("Vik");
        String rev = reviewer();
        long id = create(author, deal("Bread deal")).get("id").asLong();

        verdict("hold");
        long cid = read(send(post("/api/deals/" + id + "/comments"), replier, Map.of("body", "dm me for a better deal"))).get("id").asLong();
        assertEquals(0, read(send(get("/api/deals/" + id + "/comments"), author, null)).size());
        assertEquals(1, read(send(get("/api/deals/" + id + "/comments"), replier, null)).size());
        assertEquals(0, read(send(get("/api/deals/" + id), author, null)).get("commentCount").asInt());

        send(post("/api/deals/review/comments/" + cid), rev, Map.of("action", "RESTORE")).andExpect(status().isOk());
        assertEquals(1, read(send(get("/api/deals/" + id + "/comments"), author, null)).size());
        assertEquals(1, read(send(get("/api/deals/" + id), author, null)).get("commentCount").asInt());
    }

    @Test
    void threeReportsHideAReply() throws Exception {
        String author = signUp("Wes");
        long id = create(author, deal("Rice deal")).get("id").asLong();
        long cid = read(send(post("/api/deals/" + id + "/comments"), author, Map.of("body", "rude reply"))).get("id").asLong();
        send(post("/api/deals/comments/" + cid + "/report"), author, Map.of("reason", "SPAM")).andExpect(status().isBadRequest());
        for (int i = 0; i < 3; i++) {
            send(post("/api/deals/comments/" + cid + "/report"), signUp("R" + i), Map.of("reason", "HARASSMENT_OR_HATE")).andExpect(status().isOk());
        }
        String reader = signUp("Xan");
        assertEquals(0, read(send(get("/api/deals/" + id + "/comments"), reader, null)).size());
    }

    @Test
    void savesAreAPrivateListAndVideoFeedHasOnlyVideos() throws Exception {
        String author = signUp("Yara");
        String me = signUp("Zed");
        Map<String, Object> v = deal("Video only deal");
        v.put("videoUrl", "https://www.tiktok.com/@shop/video/7350000000000000000");
        long video = create(author, v).get("id").asLong();
        long plain = create(author, deal("No video deal")).get("id").asLong();

        JsonNode videos = read(send(get("/api/deals?video=true&size=50"), me, null).andExpect(status().isOk()));
        boolean sawVideo = false;
        for (JsonNode n : videos.get("content")) {
            assertFalse(n.get("videoUrl").isNull());
            assertNotEquals(plain, n.get("id").asLong());
            sawVideo |= n.get("id").asLong() == video;
        }
        assertTrue(sawVideo);

        assertTrue(read(send(put("/api/deals/" + plain + "/save"), me, Map.of("saved", true))).get("saved").asBoolean());
        send(put("/api/deals/" + video + "/save"), me, Map.of("saved", true)).andExpect(status().isOk());
        JsonNode saved = read(send(get("/api/deals/saved"), me, null).andExpect(status().isOk()));
        assertEquals(2, saved.get("content").size());
        assertEquals(video, saved.get("content").get(0).get("id").asLong(), "newest save first");
        assertFalse(read(send(get("/api/deals/" + plain), author, null)).get("saved").asBoolean(), "saves are per person");

        assertFalse(read(send(put("/api/deals/" + plain + "/save"), me, Map.of("saved", false))).get("saved").asBoolean());
        assertEquals(1, read(send(get("/api/deals/saved"), me, null)).get("content").size());
    }

    @Test
    void repliesToRepliesStayOneLevelDeep() throws Exception {
        String a = signUp("Abe");
        String b = signUp("Bea");
        long id = create(a, deal("Thread deal")).get("id").asLong();
        long top = read(send(post("/api/deals/" + id + "/comments"), b, Map.of("body", "Is it in Katy too?"))).get("id").asLong();
        long answer = read(send(post("/api/deals/" + id + "/comments"), a, Map.of("body", "Yes", "parentId", top))).get("parentId").asLong();
        assertEquals(top, answer);
        JsonNode deeper = read(send(post("/api/deals/" + id + "/comments"), b, Map.of("body", "Thanks", "parentId", answer)));
        assertEquals(top, deeper.get("parentId").asLong());

        long other = create(a, deal("Other deal")).get("id").asLong();
        send(post("/api/deals/" + other + "/comments"), b, Map.of("body", "x", "parentId", top)).andExpect(status().isNotFound());
    }
}

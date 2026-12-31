package com.springboot.api.expensetracker.community;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Deal posts and votes through the real security chain and H2. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DealPostsIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired DealPostRepository posts;

    private String signUp(String name) throws Exception {
        String body = json.writeValueAsString(Map.of("name", name, "email", "d" + UUID.randomUUID() + "@example.com", "password", "Password1"));
        String r = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("session").getValue();
        return "Bearer " + r;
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

    private static Map<String, Object> deal(String title, String category) {
        Map<String, Object> d = new HashMap<>();
        d.put("title", title);
        d.put("body", "Found it on the weekly flyer.");
        d.put("category", category);
        d.put("store", "H-E-B");
        d.put("channel", "IN_STORE");
        d.put("price", 3.5);
        d.put("city", "Houston");
        return d;
    }

    private long create(String bearer, Map<String, Object> deal) throws Exception {
        return read(send(post("/api/deals"), bearer, deal).andExpect(status().isOk())).get("id").asLong();
    }

    @Test
    void createReadAndListByCategory() throws Exception {
        String sean = signUp("Sean Test");
        String cat = "Pets";
        long id = create(sean, deal("Dog food 2 for 1", "pets"));

        JsonNode one = read(send(get("/api/deals/" + id), sean, null).andExpect(status().isOk()));
        assertEquals("Pets", one.get("category").asString());
        assertTrue(one.get("authorUsername").asString().startsWith("sean_test"), "posts show the @username");
        assertTrue(one.get("mine").asBoolean());
        assertEquals(0, one.get("score").asInt());
        assertFalse(one.toString().contains("@example.com"), "email must not leak");

        JsonNode feed = read(send(get("/api/deals?category=" + cat), sean, null).andExpect(status().isOk()));
        boolean found = false;
        for (JsonNode p : feed.get("content")) {
            assertEquals(cat, p.get("category").asString());
            found |= p.get("id").asLong() == id;
        }
        assertTrue(found);
    }

    @Test
    void votesMoveTheScoreAndTopSortsByIt() throws Exception {
        String author = signUp("Ana Author");
        String voter = signUp("Vic Voter");
        long low = create(author, deal("Low deal", "Gifts"));
        long high = create(author, deal("High deal", "Gifts"));

        assertEquals(1, read(send(put("/api/deals/" + high + "/vote"), voter, Map.of("value", 1))).get("score").asInt());
        assertEquals(-1, read(send(put("/api/deals/" + low + "/vote"), voter, Map.of("value", -1))).get("score").asInt());
        // Switching a vote moves the score by two; repeating it changes nothing.
        assertEquals(1, read(send(put("/api/deals/" + low + "/vote"), voter, Map.of("value", 1))).get("score").asInt());
        JsonNode same = read(send(put("/api/deals/" + low + "/vote"), voter, Map.of("value", 1)));
        assertEquals(1, same.get("score").asInt());
        assertEquals(1, same.get("myVote").asInt());
        assertEquals(0, read(send(put("/api/deals/" + low + "/vote"), voter, Map.of("value", 0))).get("score").asInt());

        JsonNode top = read(send(get("/api/deals?sort=top&category=Gifts&size=50"), voter, null).andExpect(status().isOk()));
        int highAt = -1, lowAt = -1;
        for (int i = 0; i < top.get("content").size(); i++) {
            long pid = top.get("content").get(i).get("id").asLong();
            if (pid == high) highAt = i;
            if (pid == low) lowAt = i;
        }
        assertTrue(highAt >= 0 && lowAt > highAt, "higher score first");

        send(put("/api/deals/" + high + "/vote"), author, Map.of("value", 1)).andExpect(status().isBadRequest());
        send(put("/api/deals/" + high + "/vote"), voter, Map.of("value", 2)).andExpect(status().isBadRequest());
    }

    @Test
    void onlyTheAuthorCanEditOrDelete() throws Exception {
        String author = signUp("Ana");
        String other = signUp("Ollie");
        long id = create(author, deal("Gym promo", "Gym"));

        Map<String, Object> edit = deal("Gym promo, $0 joining fee", "Gym");
        send(put("/api/deals/" + id), other, edit).andExpect(status().isNotFound());
        send(delete("/api/deals/" + id), other, null).andExpect(status().isNotFound());

        JsonNode edited = read(send(put("/api/deals/" + id), author, edit).andExpect(status().isOk()));
        assertEquals("Gym promo, $0 joining fee", edited.get("title").asString());
        assertFalse(edited.get("updatedAt").isNull());

        send(put("/api/deals/" + id + "/vote"), other, Map.of("value", 1)).andExpect(status().isOk());
        send(delete("/api/deals/" + id), author, null).andExpect(status().isOk());
        send(get("/api/deals/" + id), author, null).andExpect(status().isNotFound());
    }

    @Test
    void rejectsBadInput() throws Exception {
        String s = signUp("Val");
        send(post("/api/deals"), s, deal("x", "Not A Category")).andExpect(status().isBadRequest());

        Map<String, Object> online = deal("Online deal", "Clothing");
        online.put("channel", "ONLINE");
        send(post("/api/deals"), s, online).andExpect(status().isBadRequest());
        online.put("url", "javascript:alert(1)");
        send(post("/api/deals"), s, online).andExpect(status().isBadRequest());
        online.put("url", "https://example.com/sale");
        send(post("/api/deals"), s, online).andExpect(status().isOk());

        Map<String, Object> ended = deal("Old deal", "Clothing");
        ended.put("expiresOn", LocalDate.now().minusDays(10).toString());
        send(post("/api/deals"), s, ended).andExpect(status().isBadRequest());

        Map<String, Object> blank = deal(" ", "Clothing");
        send(post("/api/deals"), s, blank).andExpect(status().isBadRequest());

        send(get("/api/deals?sort=hot"), s, null).andExpect(status().isBadRequest());
        send(get("/api/deals?size=500"), s, null).andExpect(status().isBadRequest());
        mvc.perform(get("/api/deals")).andExpect(status().isUnauthorized());
    }

    @Test
    void hiddenPostsLeaveTheFeedButTheAuthorStillSeesThem() throws Exception {
        String author = signUp("Hana");
        String other = signUp("Omar");
        long id = create(author, deal("Under review deal", "Charity"));
        DealPost p = posts.findById(id).orElseThrow();
        p.setStatus(DealStatus.UNDER_REVIEW);
        posts.saveAndFlush(p);

        JsonNode feed = read(send(get("/api/deals?category=Charity&size=50"), other, null));
        for (JsonNode n : feed.get("content")) {
            assertNotEquals(id, n.get("id").asLong());
        }
        send(get("/api/deals/" + id), other, null).andExpect(status().isNotFound());
        send(put("/api/deals/" + id + "/vote"), other, Map.of("value", 1)).andExpect(status().isNotFound());
        assertEquals("UNDER_REVIEW", read(send(get("/api/deals/" + id), author, null)).get("status").asString());
    }

    @Test
    void deletingAnAccountRemovesTheirPostsAndVotes() throws Exception {
        String leaver = signUp("Lee");
        String stayer = signUp("Sam");
        long leaversPost = create(leaver, deal("Leaver's deal", "Travel"));
        long stayersPost = create(stayer, deal("Stayer's deal", "Travel"));
        send(put("/api/deals/" + stayersPost + "/vote"), leaver, Map.of("value", 1)).andExpect(status().isOk());
        send(put("/api/deals/" + leaversPost + "/vote"), stayer, Map.of("value", 1)).andExpect(status().isOk());

        send(delete("/api/auth/delete"), leaver, null).andExpect(status().isOk());

        assertTrue(posts.findById(leaversPost).isEmpty());
        assertEquals(0, read(send(get("/api/deals/" + stayersPost), stayer, null)).get("score").asInt());
    }

    @Test
    void reportsFromThreePeopleHideAPostForReview() throws Exception {
        String author = signUp("Rita");
        long id = create(author, deal("Too good to be true", "Investments"));
        send(post("/api/deals/" + id + "/report"), author, Map.of("reason", "SPAM")).andExpect(status().isBadRequest());

        String r1 = signUp("One");
        send(post("/api/deals/" + id + "/report"), r1, Map.of("reason", "SCAM_OR_FAKE", "note", "Fake link")).andExpect(status().isOk());
        // Reporting twice counts once.
        send(post("/api/deals/" + id + "/report"), r1, Map.of("reason", "SCAM_OR_FAKE")).andExpect(status().isOk());
        send(post("/api/deals/" + id + "/report"), signUp("Two"), Map.of("reason", "SPAM")).andExpect(status().isOk());
        assertEquals(DealStatus.VISIBLE, posts.findById(id).orElseThrow().getStatus());

        send(post("/api/deals/" + id + "/report"), signUp("Three"), Map.of("reason", "SPAM")).andExpect(status().isOk());
        assertEquals(DealStatus.UNDER_REVIEW, posts.findById(id).orElseThrow().getStatus());
        send(get("/api/deals/" + id), r1, null).andExpect(status().isNotFound());
        assertEquals("UNDER_REVIEW", read(send(get("/api/deals/" + id), author, null)).get("status").asString());

        send(post("/api/deals/" + id + "/report"), r1, Map.of("reason", "NOT_A_REASON")).andExpect(status().isBadRequest());
        send(post("/api/deals/" + id + "/report"), r1, Map.of()).andExpect(status().isBadRequest());
    }

    @Test
    void blockingHidesThatPersonsDealsUntilUnblocked() throws Exception {
        String me = signUp("Mia");
        String pest = signUp("Pete Pest");
        long first = create(pest, deal("Pest deal one", "Home Maintenance"));
        long second = create(pest, deal("Pest deal two", "Home Maintenance"));
        send(post("/api/deals/" + first + "/block-author"), pest, null).andExpect(status().isBadRequest());

        send(post("/api/deals/" + first + "/block-author"), me, null).andExpect(status().isOk());
        send(post("/api/deals/" + first + "/block-author"), me, null).andExpect(status().isOk());

        JsonNode feed = read(send(get("/api/deals?category=Home Maintenance&size=50"), me, null));
        for (JsonNode n : feed.get("content")) {
            assertNotEquals(first, n.get("id").asLong());
            assertNotEquals(second, n.get("id").asLong());
        }
        send(get("/api/deals/" + second), me, null).andExpect(status().isNotFound());
        send(put("/api/deals/" + second + "/vote"), me, Map.of("value", 1)).andExpect(status().isNotFound());
        // The blocked person still sees their own posts, and nothing tells them.
        send(get("/api/deals/" + second), pest, null).andExpect(status().isOk());

        JsonNode blocked = read(send(get("/api/deals/blocked"), me, null).andExpect(status().isOk()));
        assertEquals(1, blocked.size());
        assertTrue(blocked.get(0).get("username").asString().startsWith("pete_pest"));
        long blockId = blocked.get(0).get("id").asLong();

        send(delete("/api/deals/blocked/" + blockId), pest, null).andExpect(status().isNotFound());
        send(delete("/api/deals/blocked/" + blockId), me, null).andExpect(status().isOk());
        send(get("/api/deals/" + second), me, null).andExpect(status().isOk());
    }

    @Test
    void deletingAnAccountRemovesTheirReportsAndBlocks() throws Exception {
        String leaver = signUp("Lou");
        String stayer = signUp("Sky");
        long stayersPost = create(stayer, deal("Sky's deal", "Education"));
        long leaversPost = create(leaver, deal("Lou's deal", "Education"));
        send(post("/api/deals/" + stayersPost + "/report"), leaver, Map.of("reason", "SPAM")).andExpect(status().isOk());
        send(post("/api/deals/" + stayersPost + "/block-author"), leaver, null).andExpect(status().isOk());
        send(post("/api/deals/" + leaversPost + "/block-author"), stayer, null).andExpect(status().isOk());

        send(delete("/api/auth/delete"), leaver, null).andExpect(status().isOk());

        assertEquals(0, read(send(get("/api/deals/blocked"), stayer, null)).size());
        assertTrue(posts.findById(leaversPost).isEmpty());
    }

    private java.util.List<Long> ids(JsonNode page) {
        java.util.List<Long> out = new java.util.ArrayList<>();
        page.get("content").forEach(n -> out.add(n.get("id").asLong()));
        return out;
    }

    @Test
    void cursorPagingWalksTheFeedWithoutRepeatsWhenNewPostsArrive() throws Exception {
        String author = signUp("Cora Cursor");
        String reader = signUp("Rhys Reader");
        java.util.List<Long> made = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            made.add(create(author, deal("Paged deal " + i, "Emergency Fund")));
        }
        String base = "/api/deals?category=Emergency Fund&size=2&cursor=";
        JsonNode first = read(send(get(base), reader, null).andExpect(status().isOk()));
        assertEquals(java.util.List.of(made.get(4), made.get(3)), ids(first));
        assertTrue(first.get("first").asBoolean());
        assertFalse(first.get("last").asBoolean());
        assertEquals(5, first.get("totalElements").asInt());

        // A post that lands between pages doesn't push anything back into the next page.
        long late = create(author, deal("Late deal", "Emergency Fund"));
        JsonNode second = read(send(get(base + first.get("nextCursor").asString()), reader, null).andExpect(status().isOk()));
        assertEquals(java.util.List.of(made.get(2), made.get(1)), ids(second));
        JsonNode third = read(send(get(base + second.get("nextCursor").asString()), reader, null).andExpect(status().isOk()));
        assertEquals(java.util.List.of(made.get(0)), ids(third));
        assertTrue(third.get("last").asBoolean());
        assertTrue(third.get("nextCursor").isNull());
        assertFalse(ids(third).contains(late));

        // Page-number paging still works and also hands out a cursor.
        JsonNode numbered = read(send(get("/api/deals?category=Emergency Fund&size=2&page=0"), reader, null));
        assertEquals(java.util.List.of(late, made.get(4)), ids(numbered));
        assertFalse(numbered.get("nextCursor").isNull());
    }

    @Test
    void topAndSavedPageByCursorToo() throws Exception {
        String author = signUp("Tess Top");
        java.util.List<String> voters = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) {
            voters.add(signUp("Voter " + i));
        }
        long a = create(author, deal("Top A", "Investments"));
        long b = create(author, deal("Top B", "Investments"));
        long c = create(author, deal("Top C", "Investments"));
        for (String v : voters) {
            send(put("/api/deals/" + b + "/vote"), v, Map.of("value", 1)).andExpect(status().isOk());
        }
        send(put("/api/deals/" + a + "/vote"), voters.get(0), Map.of("value", 1)).andExpect(status().isOk());

        String base = "/api/deals?sort=top&category=Investments&size=2&cursor=";
        JsonNode p1 = read(send(get(base), author, null));
        assertEquals(java.util.List.of(b, a), ids(p1));
        JsonNode p2 = read(send(get(base + p1.get("nextCursor").asString()), author, null));
        assertEquals(java.util.List.of(c), ids(p2));

        // A cursor from one sort is refused by another, and junk is refused too.
        send(get("/api/deals?sort=new&cursor=" + p1.get("nextCursor").asString()), author, null).andExpect(status().isBadRequest());
        send(get("/api/deals?cursor=not-a-cursor"), author, null).andExpect(status().isBadRequest());

        String saver = voters.get(1);
        for (long id : java.util.List.of(a, b, c)) {
            send(put("/api/deals/" + id + "/save"), saver, Map.of("saved", true)).andExpect(status().isOk());
        }
        JsonNode s1 = read(send(get("/api/deals/saved?size=2&cursor="), saver, null).andExpect(status().isOk()));
        assertEquals(java.util.List.of(c, b), ids(s1));
        JsonNode s2 = read(send(get("/api/deals/saved?size=2&cursor=" + s1.get("nextCursor").asString()), saver, null));
        assertEquals(java.util.List.of(a), ids(s2));
        assertTrue(s2.get("last").asBoolean());
        JsonNode byNumber = read(send(get("/api/deals/saved?size=2&page=1"), saver, null));
        assertEquals(java.util.List.of(a), ids(byNumber));
        assertTrue(byNumber.get("last").asBoolean());
    }
}

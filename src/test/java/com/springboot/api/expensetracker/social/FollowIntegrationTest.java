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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Following accounts, counts and the Following feed, through the real security chain and H2. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FollowIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired FollowRepository follows;

    private record Person(String bearer, String username) {
    }

    private Person signUp(String name) throws Exception {
        String body = json.writeValueAsString(Map.of("name", name, "email", "f" + UUID.randomUUID() + "@example.com", "password", "Password1"));
        String session = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("session").getValue();
        String bearer = "Bearer " + session;
        return new Person(bearer, read(send(get("/api/profile"), bearer, null)).get("username").asText());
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

    private long dealBy(Person author, String title) throws Exception {
        Map<String, Object> d = new HashMap<>();
        d.put("title", title);
        d.put("category", "Groceries");
        d.put("store", "Kroger");
        d.put("channel", "IN_STORE");
        return read(send(post("/api/deals"), author.bearer, d).andExpect(status().isOk())).get("id").asLong();
    }

    @Test
    void followAndUnfollowUpdateBothSidesCounts() throws Exception {
        Person fan = signUp("Fran Follower");
        Person star = signUp("Stella Star");

        JsonNode after = read(send(post("/api/people/" + star.username + "/follow"), fan.bearer, null).andExpect(status().isOk()));
        assertTrue(after.get("iFollow").asBoolean());
        assertFalse(after.get("followsMe").asBoolean());
        assertEquals(1, after.get("followers").asInt());
        assertEquals("NONE", after.get("relationship").asText(), "following isn't friendship");
        // Following twice changes nothing.
        send(post("/api/people/" + star.username + "/follow"), fan.bearer, null).andExpect(status().isOk());
        assertEquals(1, read(send(get("/api/people/" + star.username), fan.bearer, null)).get("followers").asInt());

        assertEquals(1, read(send(get("/api/profile"), star.bearer, null)).get("followers").asInt());
        assertEquals(1, read(send(get("/api/profile"), fan.bearer, null)).get("following").asInt());
        assertTrue(read(send(get("/api/people/" + fan.username), star.bearer, null)).get("followsMe").asBoolean());

        JsonNode followers = read(send(get("/api/people/" + star.username + "/followers"), star.bearer, null));
        assertEquals(fan.username, followers.get("people").get(0).get("username").asText());
        assertFalse(followers.get("people").get(0).get("iFollow").asBoolean());
        assertEquals(star.username, read(send(get("/api/people/" + fan.username + "/following"), fan.bearer, null))
                .get("people").get(0).get("username").asText());
        // Fan's lists are private to star until they follow each other.
        send(get("/api/people/" + fan.username + "/following"), star.bearer, null).andExpect(status().isForbidden());
        send(get("/api/people/" + fan.username + "/followers"), star.bearer, null).andExpect(status().isForbidden());
        send(post("/api/people/" + fan.username + "/follow"), star.bearer, null).andExpect(status().isOk());
        send(get("/api/people/" + fan.username + "/following"), star.bearer, null).andExpect(status().isOk());
        send(delete("/api/people/" + fan.username + "/follow"), star.bearer, null).andExpect(status().isOk());

        JsonNode unfollowed = read(send(delete("/api/people/" + star.username + "/follow"), fan.bearer, null).andExpect(status().isOk()));
        assertFalse(unfollowed.get("iFollow").asBoolean());
        assertEquals(0, unfollowed.get("followers").asInt());

        send(post("/api/people/" + fan.username + "/follow"), fan.bearer, null).andExpect(status().isBadRequest());
        send(post("/api/people/nobody_zz9zz9/follow"), fan.bearer, null).andExpect(status().isNotFound());
    }

    @Test
    void youCanRemoveAFollower() throws Exception {
        Person fan = signUp("Rory Remove");
        Person me = signUp("Mae Remove");
        send(post("/api/people/" + me.username + "/follow"), fan.bearer, null).andExpect(status().isOk());
        send(delete("/api/people/" + fan.username + "/follower"), me.bearer, null).andExpect(status().isOk());
        assertEquals(0, read(send(get("/api/profile"), me.bearer, null)).get("followers").asInt());
    }

    @Test
    void theFollowingFeedOnlyHasPeopleYouFollow() throws Exception {
        Person me = signUp("Fia Feed");
        Person followed = signUp("Gus Followed");
        Person other = signUp("Hank Other");
        long theirs = dealBy(followed, "Followed deal");
        long notTheirs = dealBy(other, "Someone else's deal");

        assertEquals(0, read(send(get("/api/deals/following"), me.bearer, null).andExpect(status().isOk())).get("content").size());

        send(post("/api/people/" + followed.username + "/follow"), me.bearer, null).andExpect(status().isOk());
        JsonNode feed = read(send(get("/api/deals/following"), me.bearer, null));
        assertEquals(1, feed.get("content").size());
        assertEquals(theirs, feed.get("content").get(0).get("id").asLong());
        assertEquals(followed.username, feed.get("content").get(0).get("authorUsername").asText());
        for (JsonNode p : feed.get("content")) {
            assertNotEquals(notTheirs, p.get("id").asLong());
        }
        assertEquals(1, read(send(get("/api/people/" + followed.username), me.bearer, null)).get("posts").asInt());

        // Paging by cursor, one post a page: the newer post first, then the older one, then the end.
        long newer = dealBy(followed, "Newer followed deal");
        JsonNode first = read(send(get("/api/deals/following?size=1"), me.bearer, null));
        assertEquals(newer, first.get("content").get(0).get("id").asLong());
        String cursor = first.get("nextCursor").asText();
        JsonNode second = read(send(get("/api/deals/following?size=1&cursor=" + cursor), me.bearer, null));
        assertEquals(theirs, second.get("content").get(0).get("id").asLong());
        assertTrue(second.get("last").asBoolean());
        assertTrue(second.get("nextCursor").isNull());
    }

    @Test
    void blockingRemovesFollowsBothWaysAndStopsNewOnes() throws Exception {
        Person me = signUp("Bea Block");
        Person them = signUp("Cy Block");
        send(post("/api/people/" + them.username + "/follow"), me.bearer, null).andExpect(status().isOk());
        send(post("/api/people/" + me.username + "/follow"), them.bearer, null).andExpect(status().isOk());
        dealBy(them, "Their deal");

        send(post("/api/people/" + them.username + "/block"), me.bearer, null).andExpect(status().isOk());

        assertEquals(0, read(send(get("/api/profile"), me.bearer, null)).get("followers").asInt());
        assertEquals(0, read(send(get("/api/profile"), me.bearer, null)).get("following").asInt());
        assertEquals(0, read(send(get("/api/deals/following"), me.bearer, null)).get("content").size());
        // To the blocked person, I don't exist; and I have to unblock before following.
        send(post("/api/people/" + me.username + "/follow"), them.bearer, null).andExpect(status().isNotFound());
        send(post("/api/people/" + them.username + "/follow"), me.bearer, null).andExpect(status().isBadRequest());
    }

    @Test
    void deletingAnAccountRemovesItsFollows() throws Exception {
        Person leaver = signUp("Lev Leaving");
        Person stayer = signUp("Sky Staying");
        send(post("/api/people/" + stayer.username + "/follow"), leaver.bearer, null).andExpect(status().isOk());
        send(post("/api/people/" + leaver.username + "/follow"), stayer.bearer, null).andExpect(status().isOk());

        send(delete("/api/auth/delete"), leaver.bearer, null).andExpect(status().isOk());

        JsonNode me = read(send(get("/api/profile"), stayer.bearer, null));
        assertEquals(0, me.get("followers").asInt());
        assertEquals(0, me.get("following").asInt());
    }

    @Test
    void aProfilesCountsLeaveOutTheSamePeopleAsItsLists() throws Exception {
        Person viewer = signUp("Count Viewer");
        Person owner = signUp("Count Owner");
        Person blocked = signUp("Count Blocked");
        send(post("/api/people/" + owner.username + "/follow"), viewer.bearer, null).andExpect(status().isOk());
        send(post("/api/people/" + viewer.username + "/follow"), owner.bearer, null).andExpect(status().isOk());
        send(post("/api/people/" + owner.username + "/follow"), blocked.bearer, null).andExpect(status().isOk());
        send(post("/api/people/" + blocked.username + "/block"), viewer.bearer, null).andExpect(status().is2xxSuccessful());

        JsonNode list = read(send(get("/api/people/" + owner.username + "/followers"), viewer.bearer, null));
        JsonNode showcase = read(send(get("/api/people/" + owner.username + "/showcase"), viewer.bearer, null));
        assertEquals(list.get("people").size(), showcase.get("followers").asInt(), "someone you blocked isn't counted or listed");
    }
}

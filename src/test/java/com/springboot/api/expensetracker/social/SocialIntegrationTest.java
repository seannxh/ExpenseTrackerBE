package com.springboot.api.expensetracker.social;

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

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Usernames, friends and messages through the real security chain and H2. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SocialIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserProfileRepository profiles;
    @Autowired FriendRequestRepository requests;
    @Autowired FriendshipRepository friendships;
    @Autowired ConversationRepository conversations;
    @Autowired DirectMessageRepository messages;
    @Autowired MessageReportRepository messageReports;

    /** A signed-up person: their bearer token and their username. */
    private record Person(String bearer, String username, String email) {
    }

    private Person signUp(String name) throws Exception {
        String email = "s" + UUID.randomUUID() + "@example.com";
        String body = json.writeValueAsString(Map.of("name", name, "email", email, "password", "Password1"));
        String r = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("session").getValue();
        String bearer = "Bearer " + r;
        String username = read(send(get("/api/profile"), bearer, null).andExpect(status().isOk())).get("username").asString();
        return new Person(bearer, username, email);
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

    private String fresh(String start) {
        return (start + UUID.randomUUID().toString().replace("-", "")).substring(0, 16);
    }

    private void befriend(Person a, Person b) throws Exception {
        send(post("/api/friends/requests"), a.bearer, Map.of("username", b.username)).andExpect(status().isOk());
        long id = read(send(get("/api/friends/requests"), b.bearer, null)).get("incoming").get(0).get("requestId").asLong();
        send(post("/api/friends/requests/" + id + "/accept"), b.bearer, null).andExpect(status().isOk());
    }

    private long sendText(Person from, Person to, String text) throws Exception {
        return read(send(post("/api/messages"), from.bearer, Map.of("to", to.username, "body", text))
                .andExpect(status().isOk())).get("id").asLong();
    }

    private long dealBy(Person author, String title) throws Exception {
        Map<String, Object> d = new HashMap<>();
        d.put("title", title);
        d.put("category", "Groceries");
        d.put("store", "H-E-B");
        d.put("channel", "IN_STORE");
        d.put("price", 4.25);
        return read(send(post("/api/deals"), author.bearer, d).andExpect(status().isOk())).get("id").asLong();
    }

    // ---------- Usernames ----------

    @Test
    void everyoneGetsAUsernameFromTheirNameWithASuffixWhenTaken() throws Exception {
        String name = "Zed " + UUID.randomUUID().toString().substring(0, 6);
        Person first = signUp(name);
        Person second = signUp(name);
        String base = UsernameRules.baseFrom(name, null);
        assertEquals(base, first.username);
        assertTrue(second.username.startsWith(base) && second.username.length() > base.length(),
                "the second person gets a random suffix: " + second.username);
        assertNull(UsernameRules.problemWith(second.username));
    }

    @Test
    void usernameCanBeChangedOnceThenWaitsForTheCooldown() throws Exception {
        Person p = signUp("Cora Change");
        JsonNode me = read(send(get("/api/profile"), p.bearer, null));
        assertTrue(me.get("canChangeUsernameAt").isNull(), "the made-up name can be replaced right away");
        assertEquals(30, me.get("usernameChangeDays").asInt());

        String wanted = fresh("cora_");
        JsonNode changed = read(send(put("/api/profile/username"), p.bearer, Map.of("username", "@" + wanted.toUpperCase()))
                .andExpect(status().isOk()));
        assertEquals(wanted, changed.get("username").asString(), "stored lowercase, @ dropped");
        Instant next = Instant.parse(changed.get("canChangeUsernameAt").asString());
        assertTrue(next.isAfter(Instant.now().plus(Duration.ofDays(29))));

        // Same name again is fine; a different one waits.
        send(put("/api/profile/username"), p.bearer, Map.of("username", wanted)).andExpect(status().isOk());
        JsonNode tooSoon = read(send(put("/api/profile/username"), p.bearer, Map.of("username", fresh("cora_")))
                .andExpect(status().isBadRequest()));
        assertTrue(tooSoon.get("message").asString().startsWith("You can change your username again after"));

        // 31 days later it works again.
        UserProfile row = profiles.findByUsername(wanted).orElseThrow();
        row.setUsernameChangedAt(Instant.now().minus(Duration.ofDays(31)));
        profiles.saveAndFlush(row);
        send(put("/api/profile/username"), p.bearer, Map.of("username", fresh("cora_"))).andExpect(status().isOk());
    }

    @Test
    void takenUsernamesAreRefusedWhateverTheCase() throws Exception {
        Person owner = signUp("Tara Taken");
        Person other = signUp("Otto Other");
        String name = fresh("tara_");
        send(put("/api/profile/username"), owner.bearer, Map.of("username", name)).andExpect(status().isOk());

        JsonNode taken = read(send(put("/api/profile/username"), other.bearer, Map.of("username", name.toUpperCase()))
                .andExpect(status().isConflict()));
        assertEquals("That username is already taken.", taken.get("message").asString());

        JsonNode check = read(send(get("/api/profile/username-check?username=" + name), other.bearer, null));
        assertFalse(check.get("available").asBoolean());
        assertEquals("That username is already taken.", check.get("message").asString());
        assertTrue(read(send(get("/api/profile/username-check?username=" + fresh("free_")), other.bearer, null))
                .get("available").asBoolean());
        assertEquals("That username isn't available.",
                read(send(get("/api/profile/username-check?username=admin"), other.bearer, null)).get("message").asString());
        send(put("/api/profile/username"), other.bearer, Map.of("username", "no")).andExpect(status().isBadRequest());
        send(put("/api/profile/username"), other.bearer, Map.of("username", "bad name!")).andExpect(status().isBadRequest());
    }

    @Test
    void postsShowTheUsernameAndNoOneSeesAnEmail() throws Exception {
        Person author = signUp("Paula Poster");
        Person reader = signUp("Rhea Reader");
        long id = dealBy(author, "Eggs on sale");
        JsonNode post = read(send(get("/api/deals/" + id), reader.bearer, null).andExpect(status().isOk()));
        assertEquals(author.username, post.get("authorUsername").asString());
        assertFalse(post.toString().contains("Paula"), "the real name is not shown");

        JsonNode person = read(send(get("/api/people/" + author.username), reader.bearer, null));
        JsonNode search = read(send(get("/api/people?q=" + author.username.substring(0, 6)), reader.bearer, null));
        for (JsonNode n : new JsonNode[]{post, person, search}) {
            assertFalse(n.toString().contains("@example.com"), "no email in " + n);
            assertFalse(n.toString().contains(author.email));
        }
    }

    // ---------- Friends ----------

    @Test
    void sendCancelAcceptAndDeclineFriendRequests() throws Exception {
        Person ann = signUp("Ann Asker");
        Person ben = signUp("Ben Bee");
        Person cal = signUp("Cal Cee");

        JsonNode sent = read(send(post("/api/friends/requests"), ann.bearer, Map.of("username", "@" + ben.username))
                .andExpect(status().isOk()));
        assertEquals("REQUEST_SENT", sent.get("relationship").asString());
        // Sending again changes nothing.
        send(post("/api/friends/requests"), ann.bearer, Map.of("username", ben.username)).andExpect(status().isOk());
        assertEquals(1, read(send(get("/api/friends/requests"), ann.bearer, null)).get("outgoing").size());

        JsonNode benInbox = read(send(get("/api/friends/requests"), ben.bearer, null));
        assertEquals(1, benInbox.get("incoming").size());
        assertEquals(ann.username, benInbox.get("incoming").get(0).get("username").asString());
        long requestId = benInbox.get("incoming").get(0).get("requestId").asLong();
        assertEquals(1, read(send(get("/api/messages/unread"), ben.bearer, null)).get("friendRequests").asInt());

        // Only the recipient can accept; only the sender can cancel.
        send(post("/api/friends/requests/" + requestId + "/accept"), ann.bearer, null).andExpect(status().isNotFound());
        send(delete("/api/friends/requests/" + requestId), ben.bearer, null).andExpect(status().isNotFound());

        JsonNode accepted = read(send(post("/api/friends/requests/" + requestId + "/accept"), ben.bearer, null)
                .andExpect(status().isOk()));
        assertEquals("FRIENDS", accepted.get("relationship").asString());
        assertEquals(ben.username, read(send(get("/api/friends"), ann.bearer, null)).get(0).get("username").asString());
        assertEquals(0, read(send(get("/api/friends/requests"), ben.bearer, null)).get("incoming").size());

        // Cancel
        send(post("/api/friends/requests"), ann.bearer, Map.of("username", cal.username)).andExpect(status().isOk());
        long toCal = read(send(get("/api/friends/requests"), ann.bearer, null)).get("outgoing").get(0).get("requestId").asLong();
        send(delete("/api/friends/requests/" + toCal), ann.bearer, null).andExpect(status().isOk());
        assertEquals(0, read(send(get("/api/friends/requests"), cal.bearer, null)).get("incoming").size());

        // Decline
        send(post("/api/friends/requests"), cal.bearer, Map.of("username", ann.username)).andExpect(status().isOk());
        long fromCal = read(send(get("/api/friends/requests"), ann.bearer, null)).get("incoming").get(0).get("requestId").asLong();
        send(post("/api/friends/requests/" + fromCal + "/decline"), ann.bearer, null).andExpect(status().isOk());
        assertEquals("NONE", read(send(get("/api/people/" + ann.username), cal.bearer, null)).get("relationship").asString());

        send(post("/api/friends/requests"), ann.bearer, Map.of("username", ann.username)).andExpect(status().isBadRequest());
        send(post("/api/friends/requests"), ann.bearer, Map.of("username", "nobody_" + "x9x9x9")).andExpect(status().isNotFound());
    }

    @Test
    void requestingSomeoneWhoAlreadyAskedYouMakesYouFriends() throws Exception {
        Person a = signUp("Ava Mutual");
        Person b = signUp("Bo Mutual");
        send(post("/api/friends/requests"), a.bearer, Map.of("username", b.username)).andExpect(status().isOk());
        JsonNode r = read(send(post("/api/friends/requests"), b.bearer, Map.of("username", a.username)));
        assertEquals("FRIENDS", r.get("relationship").asString());
        assertEquals(0, read(send(get("/api/friends/requests"), a.bearer, null)).get("outgoing").size());
    }

    @Test
    void unfriendingEndsTheChatButKeepsItsHistory() throws Exception {
        Person a = signUp("Uma Unfriend");
        Person b = signUp("Vic Unfriend");
        befriend(a, b);
        sendText(a, b, "see you at 3");
        send(delete("/api/friends/" + b.username), a.bearer, null).andExpect(status().isOk());

        JsonNode chat = read(send(get("/api/messages/with/" + a.username), b.bearer, null).andExpect(status().isOk()));
        assertFalse(chat.get("canMessage").asBoolean());
        assertEquals(1, chat.get("messages").size());
        send(post("/api/messages"), b.bearer, Map.of("to", a.username, "body", "hello?")).andExpect(status().isBadRequest());
    }

    // ---------- Blocking ----------

    @Test
    void blockingEndsTheFriendshipAndStopsRequestsAndMessages() throws Exception {
        Person me = signUp("Bree Blocker");
        Person pest = signUp("Pat Pest");
        befriend(me, pest);
        sendText(pest, me, "hey");
        assertEquals(1, read(send(get("/api/messages/unread"), me.bearer, null)).get("messages").asInt());

        send(post("/api/people/" + pest.username + "/block"), me.bearer, null).andExpect(status().isOk());

        assertEquals(0, read(send(get("/api/friends"), me.bearer, null)).size());
        assertEquals(0, read(send(get("/api/friends"), pest.bearer, null)).size());
        assertEquals(0, read(send(get("/api/messages/unread"), me.bearer, null)).get("messages").asInt());
        assertEquals(0, read(send(get("/api/messages"), me.bearer, null)).size());
        assertEquals("BLOCKED", read(send(get("/api/people/" + pest.username), me.bearer, null)).get("relationship").asString());

        // To the blocked person, the blocker doesn't exist.
        send(get("/api/people/" + me.username), pest.bearer, null).andExpect(status().isNotFound());
        assertEquals(0, read(send(get("/api/people?q=" + me.username), pest.bearer, null)).size());
        send(post("/api/friends/requests"), pest.bearer, Map.of("username", me.username)).andExpect(status().isNotFound());
        send(post("/api/messages"), pest.bearer, Map.of("to", me.username, "body", "please")).andExpect(status().isNotFound());
        send(get("/api/messages/with/" + me.username), pest.bearer, null).andExpect(status().isNotFound());
        assertEquals(0, read(send(get("/api/messages"), pest.bearer, null)).size());

        // Unblocking doesn't bring the friendship back.
        send(delete("/api/people/" + pest.username + "/block"), me.bearer, null).andExpect(status().isOk());
        assertEquals("NONE", read(send(get("/api/people/" + pest.username), me.bearer, null)).get("relationship").asString());
    }

    @Test
    void blockingFromADealPostAlsoEndsTheFriendship() throws Exception {
        Person me = signUp("Dee Dealblock");
        Person them = signUp("Eli Dealblock");
        befriend(me, them);
        long id = dealBy(them, "Coffee beans");
        send(post("/api/deals/" + id + "/block-author"), me.bearer, null).andExpect(status().isOk());
        assertEquals(0, read(send(get("/api/friends"), me.bearer, null)).size());
        send(post("/api/messages"), them.bearer, Map.of("to", me.username, "body", "hi")).andExpect(status().isNotFound());
    }

    // ---------- Messages ----------

    @Test
    void friendsCanMessageAndPollForNewOnes() throws Exception {
        Person a = signUp("Mo Message");
        Person b = signUp("Nia Message");
        Person stranger = signUp("Stan Stranger");
        send(post("/api/messages"), a.bearer, Map.of("to", b.username, "body", "hi")).andExpect(status().isBadRequest());
        befriend(a, b);

        long first = sendText(a, b, "  are you going to H-E-B?  ");
        long second = sendText(b, a, "yes, at 5");
        long third = sendText(a, b, "grab eggs");

        JsonNode chat = read(send(get("/api/messages/with/" + a.username), b.bearer, null).andExpect(status().isOk()));
        assertTrue(chat.get("canMessage").asBoolean());
        assertEquals(3, chat.get("messages").size());
        assertEquals("are you going to H-E-B?", chat.get("messages").get(0).get("body").asString());
        assertFalse(chat.get("messages").get(0).get("mine").asBoolean());
        assertTrue(chat.get("messages").get(1).get("mine").asBoolean());

        JsonNode newer = read(send(get("/api/messages/with/" + a.username + "?after=" + second), b.bearer, null));
        assertEquals(1, newer.get("messages").size());
        assertEquals(third, newer.get("messages").get(0).get("id").asLong());

        JsonNode list = read(send(get("/api/messages"), b.bearer, null));
        assertEquals(a.username, list.get(0).get("username").asString());
        assertEquals("grab eggs", list.get(0).get("preview").asString());
        // Replying counts as reading what came before, so only "grab eggs" is unread.
        assertEquals(1, list.get(0).get("unread").asInt());
        assertEquals(1, read(send(get("/api/messages/unread"), b.bearer, null)).get("messages").asInt());

        // The read marker never moves back.
        send(post("/api/messages/with/" + a.username + "/read"), b.bearer, Map.of("upTo", first)).andExpect(status().isOk());
        assertEquals(1, read(send(get("/api/messages/unread"), b.bearer, null)).get("messages").asInt());
        send(post("/api/messages/with/" + a.username + "/read"), b.bearer, Map.of("upTo", third)).andExpect(status().isOk());
        assertEquals(0, read(send(get("/api/messages/unread"), b.bearer, null)).get("messages").asInt());

        // Strangers can't read or post in a chat that isn't theirs, and empty messages are refused.
        JsonNode theirView = read(send(get("/api/messages/with/" + a.username), stranger.bearer, null));
        assertEquals(0, theirView.get("messages").size());
        send(post("/api/messages"), a.bearer, Map.of("to", b.username, "body", "   ")).andExpect(status().isBadRequest());
        send(post("/api/messages"), a.bearer, Map.of("to", b.username, "body", "x".repeat(1001))).andExpect(status().isBadRequest());
    }

    @Test
    void olderMessagesLoadAPageAtATime() throws Exception {
        Person a = signUp("Pia Pager");
        Person b = signUp("Quin Pager");
        befriend(a, b);
        for (int i = 1; i <= MessageService.PAGE + 5; i++) {
            sendText(a, b, "msg " + i);
        }
        JsonNode latest = read(send(get("/api/messages/with/" + a.username), b.bearer, null));
        assertEquals(MessageService.PAGE, latest.get("messages").size());
        assertTrue(latest.get("hasOlder").asBoolean());
        assertEquals("msg 6", latest.get("messages").get(0).get("body").asString());
        long oldestShown = latest.get("messages").get(0).get("id").asLong();

        JsonNode older = read(send(get("/api/messages/with/" + a.username + "?before=" + oldestShown), b.bearer, null));
        assertEquals(5, older.get("messages").size());
        assertFalse(older.get("hasOlder").asBoolean());
        assertEquals("msg 1", older.get("messages").get(0).get("body").asString());
    }

    @Test
    void sharingADealSendsItAsACard() throws Exception {
        Person a = signUp("Sia Sharer");
        Person b = signUp("Tom Sharer");
        Person author = signUp("Una Author");
        befriend(a, b);
        long deal = dealBy(author, "Avocados 3 for $2");

        JsonNode sent = read(send(post("/api/messages"), a.bearer, Map.of("to", b.username, "sharedPostId", deal, "body", "look"))
                .andExpect(status().isOk()));
        JsonNode card = sent.get("sharedPost");
        assertTrue(card.get("available").asBoolean());
        assertEquals("Avocados 3 for $2", card.get("title").asString());
        assertEquals(author.username, card.get("authorUsername").asString());

        JsonNode chat = read(send(get("/api/messages/with/" + a.username), b.bearer, null));
        assertEquals(deal, chat.get("messages").get(0).get("sharedPost").get("id").asLong());

        // A share with no text previews as a deal; a missing post can't be shared.
        send(post("/api/messages"), b.bearer, Map.of("to", a.username, "sharedPostId", deal)).andExpect(status().isOk());
        assertEquals("Shared a deal", read(send(get("/api/messages"), a.bearer, null)).get(0).get("preview").asString());
        send(post("/api/messages"), a.bearer, Map.of("to", b.username, "sharedPostId", 999999999)).andExpect(status().isNotFound());

        // Once the author deletes the post, the card says it's gone.
        send(delete("/api/deals/" + deal), author.bearer, null).andExpect(status().isOk());
        JsonNode after = read(send(get("/api/messages/with/" + a.username), b.bearer, null));
        assertFalse(after.get("messages").get(0).get("sharedPost").get("available").asBoolean());
        assertTrue(after.get("messages").get(0).get("sharedPost").get("title").isNull());
    }

    @Test
    void sharingAClipCarriesItsVideoLink() throws Exception {
        Person a = signUp("Cleo Clip");
        Person b = signUp("Dax Clip");
        befriend(a, b);
        Map<String, Object> clip = new HashMap<>();
        clip.put("title", "Costco haul under $50");
        clip.put("category", "Groceries");
        clip.put("store", "Costco");
        clip.put("channel", "IN_STORE");
        clip.put("videoUrl", "https://www.tiktok.com/@someone/video/123");
        long id = read(send(post("/api/deals"), b.bearer, clip).andExpect(status().isOk())).get("id").asLong();

        JsonNode sent = read(send(post("/api/messages"), a.bearer, Map.of("to", b.username, "sharedPostId", id))
                .andExpect(status().isOk()));
        assertEquals("https://www.tiktok.com/@someone/video/123", sent.get("sharedPost").get("videoUrl").asString());
    }

    @Test
    void reportingAMessageYouReceived() throws Exception {
        Person a = signUp("Ray Reporter");
        Person b = signUp("Sal Sender");
        Person c = signUp("Ty Third");
        befriend(a, b);
        long id = sendText(b, a, "buy my crypto");
        Map<String, Object> report = Map.of("reason", "SCAM_OR_FAKE", "note", "spam link");

        send(post("/api/messages/" + id + "/report"), b.bearer, report).andExpect(status().isNotFound());
        send(post("/api/messages/" + id + "/report"), c.bearer, report).andExpect(status().isNotFound());
        send(post("/api/messages/" + id + "/report"), a.bearer, report).andExpect(status().isOk());
        send(post("/api/messages/" + id + "/report"), a.bearer, report).andExpect(status().isOk());
        assertTrue(messageReports.existsByMessageIdAndReporterId(id, profiles.findByUsername(a.username).orElseThrow().getUserId()));
    }

    // ---------- Account deletion ----------

    @Test
    void deletingAnAccountRemovesTheirProfileFriendsRequestsAndMessages() throws Exception {
        Person leaver = signUp("Leo Leaver");
        Person friend = signUp("Fay Friend");
        Person asked = signUp("Gus Asked");
        befriend(leaver, friend);
        long msg = sendText(leaver, friend, "bye");
        long reply = sendText(friend, leaver, "nooo");
        send(post("/api/messages/" + reply + "/report"), leaver.bearer, Map.of("reason", "OTHER")).andExpect(status().isOk());
        send(post("/api/friends/requests"), leaver.bearer, Map.of("username", asked.username)).andExpect(status().isOk());
        Long leaverId = profiles.findByUsername(leaver.username).orElseThrow().getUserId();
        Long friendId = profiles.findByUsername(friend.username).orElseThrow().getUserId();
        Long conversationId = conversations.findByLowUserIdAndHighUserId(Math.min(leaverId, friendId),
                Math.max(leaverId, friendId)).orElseThrow().getId();

        send(delete("/api/auth/delete"), leaver.bearer, null).andExpect(status().isOk());

        assertTrue(profiles.findByUsername(leaver.username).isEmpty());
        assertFalse(friendships.existsByLowUserIdAndHighUserId(Math.min(leaverId, friendId), Math.max(leaverId, friendId)));
        assertTrue(requests.findBySenderIdOrderByCreatedAtDesc(leaverId).isEmpty());
        assertTrue(conversations.findById(conversationId).isEmpty());
        assertTrue(messages.findById(msg).isEmpty());
        assertTrue(messages.findById(reply).isEmpty());
        assertFalse(messageReports.existsByMessageIdAndReporterId(reply, leaverId));

        assertEquals(0, read(send(get("/api/friends"), friend.bearer, null)).size());
        assertEquals(0, read(send(get("/api/messages"), friend.bearer, null)).size());
        assertEquals(0, read(send(get("/api/friends/requests"), asked.bearer, null)).get("incoming").size());
        send(get("/api/people/" + leaver.username), friend.bearer, null).andExpect(status().isNotFound());
        // The name is free again.
        assertTrue(read(send(get("/api/profile/username-check?username=" + leaver.username), friend.bearer, null))
                .get("available").asBoolean());
    }
}

package com.springboot.api.expensetracker.community;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.agent.llm.ChatCompletion;
import com.springboot.api.expensetracker.agent.llm.ChatCompletionClient;
import com.springboot.api.expensetracker.agent.llm.LlmException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * What everyone else sees while the moderation check is still thinking. The database has two connections here, so if a
 * waiting check held one, the site would stop after two posts.
 */
@SpringBootTest(properties = {"spring.datasource.hikari.maximum-pool-size=2", "spring.datasource.hikari.connection-timeout=2000"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SlowModerationIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean ChatCompletionClient llm;

    private final ExecutorService people = Executors.newCachedThreadPool();
    /** One permit per check that has started, and one per check that may answer. */
    private final Semaphore asked = new Semaphore(0);
    private final Semaphore answers = new Semaphore(0);
    private volatile boolean slow;
    private volatile boolean broken;
    private volatile boolean checkedInTransaction;

    @BeforeEach
    void scriptTheCheck() {
        when(llm.isConfigured()).thenReturn(true);
        when(llm.complete(anyString(), anyList(), anyList())).thenAnswer(call -> {
            checkedInTransaction |= TransactionSynchronizationManager.isActualTransactionActive();
            if (slow) {
                asked.release();
                assertTrue(answers.tryAcquire(20, TimeUnit.SECONDS));
            }
            if (broken) {
                throw new LlmException(LlmException.Reason.UNAVAILABLE, "down", null);
            }
            return new ChatCompletion("{\"verdict\":\"allow\",\"rule\":\"none\",\"reason\":\"fine\"}", List.of(), Map.of());
        });
    }

    @AfterEach
    void stop() {
        answers.release(100);
        people.shutdownNow();
        assertFalse(checkedInTransaction, "the check must never run inside a transaction");
    }

    private String signUp(String name) throws Exception {
        String body = json.writeValueAsString(Map.of("name", name, "email", "s" + UUID.randomUUID() + "@example.com", "password", "Password1"));
        String who = "Bearer " + mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getCookie("session").getValue();
        read(send(get("/api/profile"), who, null)); // their @username is made on first use
        return who;
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String who, Object body) throws Exception {
        request.header("Authorization", who);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private Future<MockHttpServletResponse> later(MockHttpServletRequestBuilder request, String who, Object body) {
        return people.submit(() -> send(request, who, body));
    }

    private JsonNode read(MockHttpServletResponse r) throws Exception {
        assertEquals(200, r.getStatus());
        return json.readTree(r.getContentAsString());
    }

    private void waitForChecks(int n) throws InterruptedException {
        assertTrue(asked.tryAcquire(n, 10, TimeUnit.SECONDS), "the check should have been asked " + n + " times");
    }

    private static Map<String, Object> deal(String title) {
        return Map.of("title", title, "category", "Groceries", "store", "H-E-B", "channel", "IN_STORE");
    }

    private long posted(String who, String title) throws Exception {
        return read(send(post("/api/deals"), who, deal(title))).get("id").asLong();
    }

    private boolean inFeed(String who, String title) throws Exception {
        return read(send(get("/api/deals?size=50"), who, null)).toString().contains(title);
    }

    @Test
    void manySlowPostsLeaveTheDatabaseFreeAndStayUnseen() throws Exception {
        String reader = signUp("Rita");
        List<String> authors = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            authors.add(signUp("Author" + i));
        }
        slow = true;
        List<Future<MockHttpServletResponse>> waiting = authors.stream()
                .map(a -> later(post("/api/deals"), a, deal("Slow cheese"))).toList();
        waitForChecks(6);

        assertFalse(inFeed(reader, "Slow cheese")); // the feed still answers, without the unchecked posts
        assertFalse(inFeed(authors.get(0), "Slow cheese"));

        answers.release(6);
        for (Future<MockHttpServletResponse> w : waiting) {
            assertEquals("VISIBLE", read(w.get(10, TimeUnit.SECONDS)).get("status").asString());
        }
        assertTrue(inFeed(reader, "Slow cheese"));
    }

    @Test
    void anEditShowsTheOldVersionUntilItIsChecked() throws Exception {
        String author = signUp("Edie");
        String reader = signUp("Rob");
        long id = posted(author, "Old words");
        slow = true;
        var edit = later(put("/api/deals/" + id), author, deal("New words"));
        waitForChecks(1);
        assertEquals("Old words", read(send(get("/api/deals/" + id), reader, null)).get("title").asString());
        answers.release();
        read(edit.get(10, TimeUnit.SECONDS));
        assertEquals("New words", read(send(get("/api/deals/" + id), reader, null)).get("title").asString());
    }

    @Test
    void anEditDoesNotBringBackADealThatWasDeletedOrReportedMeanwhile() throws Exception {
        String author = signUp("Dee");
        long deleted = posted(author, "Going away");
        long reported = posted(author, "Reported a lot");
        slow = true;
        var first = later(put("/api/deals/" + deleted), author, deal("Back again"));
        var second = later(put("/api/deals/" + reported), author, deal("Hiding from reports"));
        waitForChecks(2);
        assertEquals(200, send(delete("/api/deals/" + deleted), author, null).getStatus());
        for (int i = 0; i < 3; i++) {
            assertEquals(200, send(post("/api/deals/" + reported + "/report"), signUp("Fan" + i), Map.of("reason", "SPAM")).getStatus());
        }
        answers.release(2);
        assertEquals(404, first.get(10, TimeUnit.SECONDS).getStatus());
        assertEquals(409, second.get(10, TimeUnit.SECONDS).getStatus());
        assertEquals("UNDER_REVIEW", read(send(get("/api/deals/" + reported), author, null)).get("status").asString());
    }

    @Test
    void repliesWaitUnseenAndCountTowardTheLimitWhileTheyDo() throws Exception {
        String author = signUp("Ola");
        String replier = signUp("Ray");
        long id = posted(author, "Bread");
        String thread = "/api/deals/" + id + "/comments";
        slow = true;
        List<Future<MockHttpServletResponse>> waiting = new ArrayList<>();
        for (int i = 0; i < DealService.MAX_COMMENTS_PER_MINUTE; i++) {
            waiting.add(later(post(thread), replier, Map.of("body", "Reply " + i)));
        }
        waitForChecks(DealService.MAX_COMMENTS_PER_MINUTE);
        assertEquals(0, read(send(get(thread), author, null)).size());
        assertEquals(429, send(post(thread), replier, Map.of("body", "One too many")).getStatus());

        answers.release(DealService.MAX_COMMENTS_PER_MINUTE);
        for (Future<MockHttpServletResponse> w : waiting) {
            read(w.get(10, TimeUnit.SECONDS));
        }
        assertEquals(DealService.MAX_COMMENTS_PER_MINUTE, read(send(get(thread), author, null)).size());
        assertEquals(DealService.MAX_COMMENTS_PER_MINUTE, read(send(get("/api/deals/" + id), author, null)).get("commentCount").asInt());
    }

    @Test
    void aReplyToADealDeletedMeanwhileIsNotSaved() throws Exception {
        String author = signUp("Pia");
        long id = posted(author, "Short lived");
        slow = true;
        var reply = later(post("/api/deals/" + id + "/comments"), signUp("Quin"), Map.of("body", "Nice"));
        waitForChecks(1);
        assertEquals(200, send(delete("/api/deals/" + id), author, null).getStatus());
        answers.release();
        assertEquals(404, reply.get(10, TimeUnit.SECONDS).getStatus());
    }

    @Test
    void aCheckThatFailsHoldsThePostForAReviewer() throws Exception {
        broken = true;
        String author = signUp("Sol");
        assertEquals("UNDER_REVIEW", read(send(post("/api/deals"), author, deal("Unchecked tea"))).get("status").asString());
        assertFalse(inFeed(signUp("Tess"), "Unchecked tea"));
    }
}

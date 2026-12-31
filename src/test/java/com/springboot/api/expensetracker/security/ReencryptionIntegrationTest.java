package com.springboot.api.expensetracker.security;

import com.springboot.api.expensetracker.bank.BankConnection;
import com.springboot.api.expensetracker.bank.BankConnectionRepository;
import com.springboot.api.expensetracker.bank.TokenCipher;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.UserRepository;
import com.springboot.api.expensetracker.social.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** A key swap on a small database: old rows open, move to the new key, and a stopped run carries on. */
@SpringBootTest(properties = {
        "app.social.message-key=" + ReencryptionIntegrationTest.NEW, "app.social.message-key-old=" + ReencryptionIntegrationTest.OLD,
        "app.bank.token-key=" + ReencryptionIntegrationTest.NEW, "app.bank.token-key-old=" + ReencryptionIntegrationTest.OLD})
@ActiveProfiles("test")
class ReencryptionIntegrationTest {

    static final String OLD = "old-key-old-key-old-key-old-key-old-key";
    static final String NEW = "new-key-new-key-new-key-new-key-new-key";
    static final String LOST = "lost-key-lost-key-lost-key-lost-key-lost";

    @Autowired Reencryption reencryption;
    @Autowired List<Reencryption.Rows> kinds;
    @Autowired BankConnectionRepository connections;
    @Autowired ConversationRepository conversations;
    @Autowired DirectMessageRepository messages;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void empty() {
        messages.deleteAll();
        connections.deleteAll();
    }

    private Reencryption.Rows rows(String name) {
        return kinds.stream().filter(k -> k.name().equals(name)).findFirst().orElseThrow();
    }

    private UserModel user() {
        UserModel u = new UserModel();
        u.setName("Key Swap");
        u.setEmail("k" + UUID.randomUUID() + "@example.com");
        return users.save(u);
    }

    private Conversation chat(UserModel a, UserModel b) {
        Conversation c = new Conversation();
        c.setLowUser(a.getId() < b.getId() ? a : b);
        c.setHighUser(a.getId() < b.getId() ? b : a);
        c.setCreatedAt(Instant.now());
        return conversations.save(c);
    }

    private Long message(Conversation c, UserModel from, String text, String key) {
        DirectMessage m = new DirectMessage();
        m.setConversation(c);
        m.setSender(from);
        m.setCreatedAt(Instant.now());
        if (key == null) {
            m.setBody(text);
        } else {
            m.setSealedBody(new MessageCipher(key, "").seal(text, c.getId(), from.getId()));
        }
        return messages.save(m).getId();
    }

    private String sealed(Long id) {
        return jdbc.queryForObject("select sealed_body from direct_messages where id = ?", String.class, id);
    }

    private Long connection(String token, String key) {
        BankConnection c = new BankConnection();
        c.setUserId(1L);
        c.setInstitutionId("ins_1");
        c.setInstitutionName("Test Bank");
        c.setEncryptedAccessToken(new TokenCipher(key, "").encrypt(token));
        return connections.save(c).getId();
    }

    @Test
    void messagesMoveToTheNewKeyAndTheOldOneIsNoLongerNeeded() {
        UserModel a = user();
        Conversation c = chat(a, user());
        Long old = message(c, a, "from before", OLD);
        Long current = message(c, a, "from after", NEW);
        Long plain = message(c, a, "never sealed", null);
        Long lost = message(c, a, "key long gone", LOST);
        String untouched = sealed(current);
        String unreadable = sealed(lost);

        assertEquals(new Reencryption.Result(1, 1), reencryption.run(rows("chat messages")));

        MessageCipher onlyNew = new MessageCipher(NEW, "");
        assertEquals("from before", onlyNew.open(sealed(old), c.getId(), a.getId()));
        assertEquals(untouched, sealed(current), "already on the new key");
        assertEquals(unreadable, sealed(lost), "a row nobody can open is never touched");
        assertNull(sealed(plain));
        assertEquals(new Reencryption.Result(0, 1), reencryption.run(rows("chat messages")), "a second run changes nothing");
    }

    @Test
    void bankTokensMoveToo() {
        Long old = connection("access-1", OLD);
        connection("access-2", NEW);
        assertEquals(new Reencryption.Result(1, 0), reencryption.run(rows("bank connections")));
        assertEquals("access-1", new TokenCipher(NEW, "").decrypt(connections.findById(old).orElseThrow().getEncryptedAccessToken()));
    }

    @Test
    void aStoppedRunCarriesOnAndCrossesBatches() {
        UserModel a = user();
        Conversation c = chat(a, user());
        for (int i = 0; i < 205; i++) {
            message(c, a, "message " + i, OLD);
        }
        Reencryption.Batch first = rows("chat messages").next(0); // stopped after one batch
        assertEquals(200, first.resealed());
        assertEquals(new Reencryption.Result(5, 0), reencryption.run(rows("chat messages")));
        MessageCipher onlyNew = new MessageCipher(NEW, "");
        messages.findAll().forEach(m -> assertTrue(onlyNew.open(m.getSealedBody(), c.getId(), a.getId()).startsWith("message ")));
    }

    @Test
    void aRowChangedMeanwhileIsNotOverwritten() {
        Long id = connection("access-1", OLD);
        assertEquals(0, connections.reseal(id, "what it used to hold", "something else"));
        assertEquals("access-1", new TokenCipher(OLD, "").decrypt(connections.findById(id).orElseThrow().getEncryptedAccessToken()));
    }
}

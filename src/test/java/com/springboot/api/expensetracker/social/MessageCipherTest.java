package com.springboot.api.expensetracker.social;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MessageCipherTest {

    private static final String KEY = "a-test-key-that-is-at-least-32-characters";

    @Test
    void sealsAndOpensWithAFreshIvEachTime() throws Exception {
        MessageCipher c = new MessageCipher(KEY);
        String one = c.seal("see you at 3", 7, 42);
        String two = c.seal("see you at 3", 7, 42);
        assertTrue(one.startsWith("v1:"));
        assertNotEquals(one, two, "a random IV per message means the same text never seals the same way");
        assertFalse(one.contains("see you"));
        assertEquals("see you at 3", c.open(one, 7, 42));
        assertEquals("emoji 🍕 and ünïcode", c.open(c.seal("emoji 🍕 and ünïcode", 1, 2), 1, 2));
    }

    @Test
    void aSealedMessageOnlyOpensInItsOwnChatFromItsOwnSender() throws Exception {
        MessageCipher c = new MessageCipher(KEY);
        String sealed = c.seal("private", 7, 42);
        assertThrows(IllegalStateException.class, () -> c.open(sealed, 8, 42), "moved to another chat");
        assertThrows(IllegalStateException.class, () -> c.open(sealed, 7, 43), "moved to another sender");
    }

    @Test
    void wrongKeyOrChangedTextFails() throws Exception {
        String sealed = new MessageCipher(KEY).seal("private", 7, 42);
        assertThrows(IllegalStateException.class, () -> new MessageCipher(KEY + "x").open(sealed, 7, 42));

        char[] chars = sealed.toCharArray();
        int i = chars.length - 5;
        chars[i] = chars[i] == 'A' ? 'B' : 'A';
        MessageCipher c = new MessageCipher(KEY);
        assertThrows(IllegalStateException.class, () -> c.open(new String(chars), 7, 42));
        assertThrows(IllegalStateException.class, () -> c.open("plain text", 7, 42));
        assertThrows(IllegalStateException.class, () -> c.open("v1:AAAA", 7, 42));
    }

    @Test
    void aShortOrMissingKeyLeavesItOff() throws Exception {
        assertFalse(new MessageCipher("").isConfigured());
        assertFalse(new MessageCipher("too-short").isConfigured());
        assertTrue(new MessageCipher(KEY).isConfigured());
        assertThrows(IllegalStateException.class, () -> new MessageCipher("").seal("x", 1, 2));
    }
}

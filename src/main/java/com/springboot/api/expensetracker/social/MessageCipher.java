package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.security.KeyRing;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;

/**
 * Seals chat messages with AES-256-GCM before they're saved, so someone who gets a copy of the database (a backup,
 * a leaked dump) can't read anyone's chats without the key, which lives only in the server's environment
 * ({@code MESSAGE_KEY}). Each message gets its own random 12-byte IV, and the conversation and sender ids are bound
 * in as associated data, so a sealed message copied into another chat or under another sender fails to open.
 *
 * <p>This is encryption at rest, not end-to-end: the server holds the key, so the server can read messages.
 *
 * <p>Stored form: {@code v1:} + base64(IV ‖ ciphertext ‖ tag). Keys in {@code MESSAGE_KEY_OLD} can still open older
 * messages (see {@link KeyRing}).
 */
@Component
public class MessageCipher {

    static final String VERSION = "v1:";

    private final KeyRing keys;

    @Autowired
    public MessageCipher(@Value("${app.social.message-key:}") String secret,
                         @Value("${app.social.message-key-old:}") String retired) {
        this.keys = new KeyRing("MESSAGE_KEY", secret, retired);
    }

    MessageCipher(String secret) {
        this(secret, "");
    }

    /** False until MESSAGE_KEY is set to at least 32 characters. Messages can't be sent until then. */
    public boolean isConfigured() {
        return keys.isConfigured();
    }

    public String seal(String plain, long conversationId, long senderId) {
        return VERSION + keys.seal(plain, aad(conversationId, senderId));
    }

    /** Throws if no key fits, the text was changed, or it was moved to another chat or sender. */
    public String open(String stored, long conversationId, long senderId) {
        return openWithKey(stored, conversationId, senderId).text();
    }

    KeyRing.Opened openWithKey(String stored, long conversationId, long senderId) {
        if (stored == null || !stored.startsWith(VERSION)) {
            throw new IllegalStateException("Unknown message format");
        }
        return keys.open(stored.substring(VERSION.length()), aad(conversationId, senderId));
    }

    private static byte[] aad(long conversationId, long senderId) {
        return ByteBuffer.allocate(Long.BYTES * 2).putLong(conversationId).putLong(senderId).array();
    }
}

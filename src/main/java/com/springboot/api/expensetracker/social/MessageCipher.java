package com.springboot.api.expensetracker.social;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * Seals chat messages with AES-256-GCM before they're saved, so someone who gets a copy of the database (a backup,
 * a leaked dump) can't read anyone's chats without the key, which lives only in the server's environment
 * ({@code MESSAGE_KEY}). Each message gets its own random 12-byte IV, and the conversation and sender ids are bound
 * in as associated data, so a sealed message copied into another chat or under another sender fails to open.
 *
 * <p>This is encryption at rest, not end-to-end: the server holds the key, so the server can read messages.
 *
 * <p>Stored form: {@code v1:} + base64(IV ‖ ciphertext ‖ tag). The version lets a new key be added later
 * without losing old messages.
 */
@Component
public class MessageCipher {

    static final String VERSION = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int MIN_SECRET = 32;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public MessageCipher(@Value("${app.social.message-key:}") String secret) throws GeneralSecurityException {
        String trimmed = secret == null ? "" : secret.trim();
        this.key = trimmed.length() < MIN_SECRET ? null : new SecretKeySpec(
                MessageDigest.getInstance("SHA-256").digest(trimmed.getBytes(StandardCharsets.UTF_8)), "AES");
    }

    /** False until MESSAGE_KEY is set to at least 32 characters. Messages can't be sent until then. */
    public boolean isConfigured() {
        return key != null;
    }

    public String seal(String plain, long conversationId, long senderId) {
        requireKey();
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher c = cipher(Cipher.ENCRYPT_MODE, iv);
            c.updateAAD(aad(conversationId, senderId));
            byte[] sealed = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = Arrays.copyOf(iv, IV_BYTES + sealed.length);
            System.arraycopy(sealed, 0, out, IV_BYTES, sealed.length);
            return VERSION + Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not encrypt a message", e);
        }
    }

    /** Throws if the key is wrong, the text was changed, or it was moved to another chat or sender. */
    public String open(String stored, long conversationId, long senderId) {
        requireKey();
        if (stored == null || !stored.startsWith(VERSION)) {
            throw new IllegalStateException("Unknown message format");
        }
        try {
            byte[] in = Base64.getDecoder().decode(stored.substring(VERSION.length()));
            if (in.length <= IV_BYTES) {
                throw new IllegalStateException("Sealed message is too short");
            }
            Cipher c = cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(in, IV_BYTES));
            c.updateAAD(aad(conversationId, senderId));
            return new String(c.doFinal(in, IV_BYTES, in.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (AEADBadTagException e) {
            throw new IllegalStateException("A message failed its integrity check. Was MESSAGE_KEY changed?", e);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Could not decrypt a message", e);
        }
    }

    private static byte[] aad(long conversationId, long senderId) {
        return ByteBuffer.allocate(Long.BYTES * 2).putLong(conversationId).putLong(senderId).array();
    }

    private void requireKey() {
        if (key == null) {
            throw new IllegalStateException("MESSAGE_KEY is not set");
        }
    }

    private Cipher cipher(int mode, byte[] iv) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
        return cipher;
    }
}

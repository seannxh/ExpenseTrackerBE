package com.springboot.api.expensetracker.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * AES-256-GCM with one key for writing and any number of older keys that can still read, so a key can be swapped
 * without losing what it sealed. The sealed form names no key: GCM's tag shows whether a key fits, so each is tried in
 * turn, newest first. Data and settings from before old keys existed work unchanged.
 */
public final class KeyRing {

    public static final int MIN_SECRET = 32;

    private static final Logger log = LoggerFactory.getLogger(KeyRing.class);
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    /** What was inside, and whether the current key sealed it. When it didn't, the row still needs re-encrypting. */
    public record Opened(String text, boolean current) {
    }

    private final SecretKeySpec current;
    private final List<SecretKeySpec> old = new ArrayList<>();
    private final SecureRandom random = new SecureRandom();

    /**
     * @param setting the name of the setting, for messages. Its value is never logged.
     * @param secret  the current key, 32 or more characters. Shorter or missing turns sealing off.
     * @param retired older keys, separated by commas. A single old key may itself contain commas.
     */
    public KeyRing(String setting, String secret, String retired) {
        String now = secret == null ? "" : secret.trim();
        this.current = now.length() < MIN_SECRET ? null : keyFrom(now);
        String before = retired == null ? "" : retired.trim();
        if (before.isEmpty()) {
            return;
        }
        Set<String> secrets = new LinkedHashSet<>();
        for (String part : before.split(",")) {
            secrets.add(part.trim());
        }
        secrets.add(before);
        secrets.stream().filter(s -> s.length() >= MIN_SECRET).forEach(s -> old.add(keyFrom(s)));
        if (old.isEmpty()) {
            log.warn("{}_OLD is ignored: a key has {} or more characters", setting, MIN_SECRET);
        }
    }

    public boolean isConfigured() {
        return current != null;
    }

    /** base64(IV ‖ ciphertext ‖ tag), always with the current key. {@code bound} must be the same to open it again. */
    public String seal(String plain, byte[] bound) {
        requireKey();
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            byte[] sealed = cipher(Cipher.ENCRYPT_MODE, current, iv, bound).doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = Arrays.copyOf(iv, IV_BYTES + sealed.length);
            System.arraycopy(sealed, 0, out, IV_BYTES, sealed.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not encrypt", e);
        }
    }

    /** Throws if no key fits, the text was changed, or {@code bound} is different. */
    public Opened open(String stored, byte[] bound) {
        requireKey();
        try {
            byte[] in = Base64.getDecoder().decode(stored);
            if (in.length <= IV_BYTES) {
                throw new IllegalStateException("Sealed text is too short");
            }
            String text = tryKey(current, in, bound);
            if (text != null) {
                return new Opened(text, true);
            }
            for (SecretKeySpec key : old) {
                text = tryKey(key, in, bound);
                if (text != null) {
                    return new Opened(text, false);
                }
            }
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Could not decrypt", e);
        }
        throw new IllegalStateException("No key opens this");
    }

    private static String tryKey(SecretKeySpec key, byte[] in, byte[] bound) throws GeneralSecurityException {
        try {
            byte[] plain = cipher(Cipher.DECRYPT_MODE, key, Arrays.copyOf(in, IV_BYTES), bound)
                    .doFinal(in, IV_BYTES, in.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (AEADBadTagException e) {
            return null;
        }
    }

    private void requireKey() {
        if (current == null) {
            throw new IllegalStateException("The encryption key is not set");
        }
    }

    private static SecretKeySpec keyFrom(String secret) {
        try {
            return new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8)), "AES");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Cipher cipher(int mode, SecretKeySpec key, byte[] iv, byte[] bound) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(bound);
        return cipher;
    }
}

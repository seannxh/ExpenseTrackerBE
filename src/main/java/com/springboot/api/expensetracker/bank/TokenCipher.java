package com.springboot.api.expensetracker.bank;

import com.springboot.api.expensetracker.security.KeyRing;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * AES-256-GCM for bank access tokens, so a leaked database alone does not expose anyone's bank data. New tokens use
 * {@code BANK_TOKEN_KEY}; keys in {@code BANK_TOKEN_KEY_OLD} can still open older ones (see {@link KeyRing}).
 */
@Component
public class TokenCipher {

    private static final byte[] NOTHING_BOUND = {};

    private final KeyRing keys;

    public TokenCipher(@Value("${app.bank.token-key:}") String secret, @Value("${app.bank.token-key-old:}") String retired) {
        this.keys = new KeyRing("BANK_TOKEN_KEY", secret, retired);
    }

    public boolean isConfigured() {
        return keys.isConfigured();
    }

    public String encrypt(String plain) {
        return keys.seal(plain, NOTHING_BOUND);
    }

    public String decrypt(String stored) {
        return openWithKey(stored).text();
    }

    KeyRing.Opened openWithKey(String stored) {
        return keys.open(stored, NOTHING_BOUND);
    }
}

package com.springboot.api.expensetracker.bank;

import com.springboot.api.expensetracker.security.KeyRing;
import com.springboot.api.expensetracker.security.Reencryption;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

import java.util.List;

/** Bank access tokens, for {@link Reencryption}. */
@Component
class SealedBankTokens implements Reencryption.Rows {

    static final int BATCH = 200;

    private final BankConnectionRepository rows;
    private final TokenCipher cipher;

    SealedBankTokens(BankConnectionRepository rows, TokenCipher cipher) {
        this.rows = rows;
        this.cipher = cipher;
    }

    @Override
    public String name() {
        return "bank connections";
    }

    @Override
    public boolean isConfigured() {
        return cipher.isConfigured();
    }

    @Override
    public Reencryption.Batch next(long afterId) {
        List<BankConnection> batch = rows.findByIdGreaterThanOrderById(afterId, Limit.of(BATCH));
        int resealed = 0;
        int unreadable = 0;
        for (BankConnection row : batch) {
            String sealed = row.getEncryptedAccessToken();
            KeyRing.Opened opened;
            try {
                opened = cipher.openWithKey(sealed);
            } catch (IllegalStateException e) {
                unreadable++;
                continue;
            }
            if (!opened.current()) {
                // Only if the row still holds what was read, so a newer value is never overwritten.
                resealed += rows.reseal(row.getId(), sealed, cipher.encrypt(opened.text()));
            }
        }
        return new Reencryption.Batch(batch.isEmpty() ? null : batch.get(batch.size() - 1).getId(), resealed, unreadable);
    }
}

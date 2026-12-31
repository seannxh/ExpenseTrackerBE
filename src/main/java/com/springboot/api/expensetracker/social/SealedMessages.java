package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.security.KeyRing;
import com.springboot.api.expensetracker.security.Reencryption;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

import java.util.List;

/** Chat messages, for {@link Reencryption}. Plain ones from before encryption aren't sealed, so they're left as they are. */
@Component
class SealedMessages implements Reencryption.Rows {

    static final int BATCH = 200;

    private final DirectMessageRepository rows;
    private final MessageCipher cipher;

    SealedMessages(DirectMessageRepository rows, MessageCipher cipher) {
        this.rows = rows;
        this.cipher = cipher;
    }

    @Override
    public String name() {
        return "chat messages";
    }

    @Override
    public boolean isConfigured() {
        return cipher.isConfigured();
    }

    @Override
    public Reencryption.Batch next(long afterId) {
        List<DirectMessage> batch = rows.findByIdGreaterThanAndSealedBodyIsNotNullOrderById(afterId, Limit.of(BATCH));
        int resealed = 0;
        int unreadable = 0;
        for (DirectMessage row : batch) {
            String sealed = row.getSealedBody();
            KeyRing.Opened opened;
            try {
                opened = cipher.openWithKey(sealed, row.getConversationId(), row.getSenderId());
            } catch (IllegalStateException e) {
                unreadable++;
                continue;
            }
            if (!opened.current()) {
                // Only if the row still holds what was read, so a newer value is never overwritten.
                resealed += rows.reseal(row.getId(), sealed, cipher.seal(opened.text(), row.getConversationId(), row.getSenderId()));
            }
        }
        return new Reencryption.Batch(batch.isEmpty() ? null : batch.get(batch.size() - 1).getId(), resealed, unreadable);
    }
}

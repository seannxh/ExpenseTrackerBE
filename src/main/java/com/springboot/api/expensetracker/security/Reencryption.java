package com.springboot.api.expensetracker.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * After a key swap, seals older rows again with the new key, so the old key can be thrown away. Runs in the background
 * when the server starts with {@code REENCRYPT_OLD_ROWS=true}, and never otherwise.
 *
 * <p>Safe to stop at any time: every row is saved by itself, and rows already on the new key are left alone, so the
 * next start carries on where this one stopped. A row that no key opens is counted and never touched.
 */
@Component
public class Reencryption {

    private static final Logger log = LoggerFactory.getLogger(Reencryption.class);

    /** One kind of sealed row. */
    public interface Rows {

        String name();

        boolean isConfigured();

        /** Handles the next rows after {@code afterId}, in id order. */
        Batch next(long afterId);
    }

    /** {@code lastId} is null when there was nothing left. */
    public record Batch(Long lastId, int resealed, int unreadable) {
    }

    public record Result(int resealed, int unreadable) {
    }

    private final List<Rows> kinds;
    private final boolean enabled;

    public Reencryption(List<Rows> kinds, @Value("${app.encryption.reencrypt-old-rows:false}") boolean enabled) {
        this.kinds = kinds;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onStart() {
        if (enabled) {
            Thread worker = new Thread(this::runAll, "reencryption");
            worker.setDaemon(true);
            worker.start();
        }
    }

    private void runAll() {
        for (Rows rows : kinds) {
            try {
                run(rows);
            } catch (RuntimeException e) {
                log.error("Re-encrypting {} stopped early. It carries on at the next start.", rows.name(), e);
            }
        }
    }

    public Result run(Rows rows) {
        if (!rows.isConfigured()) {
            log.info("Re-encrypting {}: skipped, no key is set", rows.name());
            return new Result(0, 0);
        }
        int resealed = 0;
        int unreadable = 0;
        long after = 0;
        for (Batch b = rows.next(after); b.lastId() != null; b = rows.next(after)) {
            resealed += b.resealed();
            unreadable += b.unreadable();
            after = b.lastId();
        }
        if (unreadable == 0) {
            log.info("Re-encrypting {}: done, {} changed. Every row is on the current key.", rows.name(), resealed);
        } else {
            log.warn("Re-encrypting {}: {} changed, and {} can't be opened by any key. Keep the old key.", rows.name(), resealed, unreadable);
        }
        return new Result(resealed, unreadable);
    }
}

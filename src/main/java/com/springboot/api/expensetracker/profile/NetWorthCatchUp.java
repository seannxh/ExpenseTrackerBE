package com.springboot.api.expensetracker.profile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * The free server is often asleep at 11:45 PM, when {@link NetWorthNightlyJob} should run. So each time it starts, this
 * first saves the points for the nights it missed.
 *
 * <p>That is exact, not a guess: nothing here can change while the server sleeps, so the saved values still are what
 * they were on those nights. It has to run before the first request is answered, because that one may change them.
 * Spring calls this once everything is set up and before the web server opens.
 */
@Component
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class NetWorthCatchUp implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(NetWorthCatchUp.class);

    private final AssetRepository assets;
    private final NetWorthHistoryService history;

    NetWorthCatchUp(AssetRepository assets, NetWorthHistoryService history) {
        this.assets = assets;
        this.history = history;
    }

    @Override
    public void afterSingletonsInstantiated() {
        try {
            int saved = run();
            log.info("net worth catch-up: {} missed points saved", saved);
        } catch (RuntimeException e) {
            log.warn("Couldn't save the net worth points for missed nights", e); // the server starts all the same
        }
    }

    int run() {
        int saved = 0;
        for (NetWorthSnapshotRepository.Latest last : history.behind()) {
            try {
                saved += history.fillMissed(last, AssetService.summarize(
                        assets.findByUserIdOrderByCreatedAtAscIdAsc(last.getUserId()), AssetResponse::ownerView));
            } catch (RuntimeException e) {
                log.warn("Couldn't save missed net worth points for user {}: {}", last.getUserId(), e.getMessage());
            }
        }
        return saved;
    }
}

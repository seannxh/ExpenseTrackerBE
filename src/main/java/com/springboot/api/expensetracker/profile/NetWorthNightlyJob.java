package com.springboot.api.expensetracker.profile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Late each evening, saves a net worth point for everyone who has assets, with their linked balances read first. */
@Component
public class NetWorthNightlyJob {

    private static final Logger log = LoggerFactory.getLogger(NetWorthNightlyJob.class);

    private final AssetRepository assets;
    private final AssetService service;
    private final NetWorthHistoryService history;

    public NetWorthNightlyJob(AssetRepository assets, AssetService service, NetWorthHistoryService history) {
        this.assets = assets;
        this.service = service;
        this.history = history;
    }

    @Scheduled(cron = "${app.net-worth.cron:0 45 23 * * *}", zone = "${app.alerts.zone:America/Chicago}")
    public void recordEveryone() {
        for (Long userId : assets.findUserIdsWithAssets()) {
            try {
                service.refreshLinked(userId, false);
            } catch (RuntimeException e) {
                log.warn("Couldn't refresh linked balances for user {}: {}", userId, e.getMessage()); // the saved ones will do
            }
            try {
                history.record(userId, AssetService.summarize(assets.findByUserIdOrderByCreatedAtAscIdAsc(userId), AssetResponse::ownerView));
            } catch (RuntimeException e) {
                // One person's bad row shouldn't cost everyone else their point for the day.
                log.warn("Couldn't save the daily net worth point for user {}: {}", userId, e.getMessage());
            }
        }
    }
}

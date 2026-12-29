package com.springboot.api.expensetracker.profile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.springboot.api.expensetracker.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * Keeps one net worth point per person per day for the chart. A point is saved whenever the net worth loads and
 * once a day by a job. The free server sleeps, so the job can miss days; missing days stay missing and are never
 * made up. History starts the day this went live, because older totals were never saved.
 */
@Service
public class NetWorthHistoryService {

    private static final Logger log = LoggerFactory.getLogger(NetWorthHistoryService.class);

    /** What the chart can ask for. */
    public enum Range { MONTH, YEAR, ALL }

    public record Point(LocalDate day, BigDecimal owned, BigDecimal owed, BigDecimal net) {
    }

    private final NetWorthSnapshotRepository snapshots;
    private final AssetRepository assets;
    private final ZoneId zone;
    private final Clock clock;

    public NetWorthHistoryService(NetWorthSnapshotRepository snapshots, AssetRepository assets,
                                  @Value("${app.alerts.zone:America/Chicago}") String zone) {
        this.snapshots = snapshots;
        this.assets = assets;
        this.zone = ZoneId.of(zone);
        this.clock = Clock.systemUTC();
    }

    LocalDate today() {
        return LocalDate.now(clock.withZone(zone));
    }

    /** Saves or updates today's point. Never fails the page that called it. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Long userId, NetWorthResponse worth) {
        LocalDate day = today();
        NetWorthSnapshot point = snapshots.findByUserIdAndTakenOn(userId, day).orElseGet(NetWorthSnapshot::new);
        point.setUserId(userId);
        point.setTakenOn(day);
        point.setOwned(worth.owned());
        point.setOwed(worth.owed());
        point.setNet(worth.netWorth());
        point.setUpdatedAt(Instant.now(clock));
        try {
            snapshots.save(point);
        } catch (DataIntegrityViolationException e) {
            // Two loads at the same moment both made today's point; the other one's is just as good.
        }
    }

    @Transactional(readOnly = true)
    public List<Point> history(Long userId, Range range) {
        LocalDate from = switch (range) {
            case MONTH -> today().minusMonths(1);
            case YEAR -> today().minusYears(1);
            case ALL -> LocalDate.of(2000, 1, 1);
        };
        return snapshots.findByUserIdAndTakenOnGreaterThanEqualOrderByTakenOnAsc(userId, from).stream()
                .map(s -> new Point(s.getTakenOn(), s.getOwned(), s.getOwed(), s.getNet()))
                .toList();
    }

    public static Range rangeOf(String value) {
        try {
            return value == null ? Range.MONTH : Range.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("range must be month, year or all");
        }
    }

    /** Late each evening, a point for everyone who has assets, from their saved values (no outside lookups). */
    @Scheduled(cron = "${app.net-worth.cron:0 45 23 * * *}", zone = "${app.alerts.zone:America/Chicago}")
    public void recordEveryone() {
        for (Long userId : assets.findUserIdsWithAssets()) {
            try {
                record(userId, AssetService.summarize(assets.findByUserIdOrderByCreatedAtAscIdAsc(userId), AssetResponse::ownerView));
            } catch (RuntimeException e) {
                // One person's bad row shouldn't cost everyone else their point for the day.
                log.warn("Couldn't save the daily net worth point for user {}: {}", userId, e.getMessage());
            }
        }
    }
}

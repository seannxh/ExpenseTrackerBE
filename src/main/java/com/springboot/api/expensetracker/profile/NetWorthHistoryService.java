package com.springboot.api.expensetracker.profile;

import com.springboot.api.expensetracker.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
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
 * once a day by {@link NetWorthNightlyJob}. The free server sleeps, so the job can miss nights; {@link NetWorthCatchUp}
 * saves those when it wakes. History starts with someone's first point: older totals were never saved.
 */
@Service
public class NetWorthHistoryService {

    /** What the chart can ask for. */
    public enum Range { MONTH, YEAR, ALL }

    public record Point(LocalDate day, BigDecimal owned, BigDecimal owed, BigDecimal net) {
    }

    private final NetWorthSnapshotRepository snapshots;
    private final ZoneId zone;
    private final Clock clock;

    public NetWorthHistoryService(NetWorthSnapshotRepository snapshots,
                                  @Value("${app.alerts.zone:America/Chicago}") String zone) {
        this.snapshots = snapshots;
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
        try {
            snapshots.save(point(point, userId, day, worth));
        } catch (DataIntegrityViolationException e) {
            // Two loads at the same moment both made today's point; the other one's is just as good.
        }
    }

    /** Who has no point for last night. */
    List<NetWorthSnapshotRepository.Latest> behind() {
        return snapshots.findLastPointsBefore(today().minusDays(1));
    }

    /** Saves {@code worth} for every day after the last point up to yesterday, a year at most. Existing points stay. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    int fillMissed(NetWorthSnapshotRepository.Latest last, NetWorthResponse worth) {
        LocalDate today = today();
        LocalDate first = last.getDay().plusDays(1);
        LocalDate oldest = today.minusYears(1);
        List<NetWorthSnapshot> points = (first.isBefore(oldest) ? oldest : first).datesUntil(today)
                .map(day -> point(new NetWorthSnapshot(), last.getUserId(), day, worth)).toList();
        snapshots.saveAll(points);
        return points.size();
    }

    private NetWorthSnapshot point(NetWorthSnapshot point, Long userId, LocalDate day, NetWorthResponse worth) {
        point.setUserId(userId);
        point.setTakenOn(day);
        point.setOwned(worth.owned());
        point.setOwed(worth.owed());
        point.setNet(worth.netWorth());
        point.setUpdatedAt(Instant.now(clock));
        return point;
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
}

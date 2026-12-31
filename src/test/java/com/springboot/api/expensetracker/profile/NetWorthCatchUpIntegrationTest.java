package com.springboot.api.expensetracker.profile;

import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Nights the sleeping server missed get their net worth point when it starts, before it answers anyone. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.scheduling.enabled=true")
@Import(NetWorthCatchUpIntegrationTest.StartOrder.class)
@ActiveProfiles("test")
class NetWorthCatchUpIntegrationTest {

    /** Notes whether the web server was already open when the last bean was ready. */
    static class StartOrder implements org.springframework.beans.factory.SmartInitializingSingleton {
        boolean open;
        Boolean openAtCatchUp;

        @EventListener
        void opened(WebServerInitializedEvent e) {
            open = true;
        }

        @Override
        public void afterSingletonsInstantiated() {
            openAtCatchUp = open;
        }
    }

    @Autowired StartOrder order;
    @Autowired NetWorthCatchUp catchUp;
    @Autowired NetWorthHistoryService history;
    @Autowired NetWorthSnapshotRepository snapshots;
    @Autowired AssetRepository assets;
    @Autowired UserRepository users;
    @LocalServerPort int port;

    @BeforeEach
    void empty() {
        snapshots.deleteAll();
        assets.deleteAll();
    }

    private Long userWith(AssetType type, String value) {
        UserModel u = new UserModel();
        u.setName("Night Owl");
        u.setEmail("n" + UUID.randomUUID() + "@example.com");
        Long id = users.save(u).getId();
        Asset a = new Asset();
        a.setUserId(id);
        a.setType(type);
        a.setName("Savings");
        a.setValue(new BigDecimal(value));
        a.setCreatedAt(Instant.now());
        a.setUpdatedAt(Instant.now());
        assets.save(a);
        return id;
    }

    private void point(Long user, LocalDate day, String net) {
        NetWorthSnapshot s = new NetWorthSnapshot();
        s.setUserId(user);
        s.setTakenOn(day);
        s.setOwned(new BigDecimal(net));
        s.setOwed(BigDecimal.ZERO);
        s.setNet(new BigDecimal(net));
        s.setUpdatedAt(Instant.now());
        snapshots.save(s);
    }

    private List<NetWorthHistoryService.Point> points(Long user) {
        return history.history(user, NetWorthHistoryService.Range.ALL);
    }

    @Test
    void savesEveryMissedNightOnceAndLeavesTodayToTheUsualSave() {
        LocalDate today = history.today();
        Long user = userWith(AssetType.INVESTMENT, "500.00");
        point(user, today.minusDays(4), "450.00");

        assertEquals(3, catchUp.run());

        List<NetWorthHistoryService.Point> saved = points(user);
        assertEquals(List.of(today.minusDays(4), today.minusDays(3), today.minusDays(2), today.minusDays(1)),
                saved.stream().map(NetWorthHistoryService.Point::day).toList());
        assertEquals(0, new BigDecimal("450").compareTo(saved.get(0).net()), "a saved point is never changed");
        assertEquals(0, new BigDecimal("500").compareTo(saved.get(3).net()));
        assertEquals(0, catchUp.run(), "starting again adds nothing");
    }

    @Test
    void leavesPeopleAloneWhoAreUpToDateOrHaveNoHistory() {
        LocalDate today = history.today();
        point(userWith(AssetType.INVESTMENT, "1.00"), today.minusDays(1), "1.00");
        point(userWith(AssetType.INVESTMENT, "1.00"), today, "1.00");
        Long neverLoaded = userWith(AssetType.INVESTMENT, "1.00");
        assertEquals(0, catchUp.run());
        assertEquals(0, points(neverLoaded).size());
    }

    @Test
    void runsBeforeTheServerAnswersAnyone() {
        assertTrue(port > 0 && order.open);
        assertFalse(order.openAtCatchUp, "a first request could otherwise change the values before they are saved");
    }
}

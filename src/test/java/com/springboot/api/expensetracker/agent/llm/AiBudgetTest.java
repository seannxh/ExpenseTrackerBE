package com.springboot.api.expensetracker.agent.llm;

import com.springboot.api.expensetracker.agent.llm.LlmException.Reason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** At $1 per million tokens each way, a token is $0.000001. Two budget objects on one database stand in for two servers. */
@SpringBootTest
@ActiveProfiles("test")
class AiBudgetTest {

    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final long PER_CALL = 1_000 + AiBudget.GUESSED_TOKENS_OUT; // $0.002 is set aside for each call below

    @Autowired JdbcTemplate jdbc;

    private Instant now = Instant.parse("2026-12-31T12:00:00Z");

    @BeforeEach
    void emptyTable() {
        jdbc.update("DELETE FROM ai_spend");
    }

    private AiBudget server(String total, String perUser) {
        return new AiBudget(jdbc, new BigDecimal(total), new BigDecimal(perUser), ONE, ONE, Clock.fixed(now, ZoneOffset.UTC));
    }

    private static Reason refused(AiBudget budget, String email) {
        return assertThrows(LlmException.class, () -> budget.reserve(email, 1_000)).getReason();
    }

    private long spentTokens(String spender) {
        return jdbc.queryForObject("SELECT spent_nanos FROM ai_spend WHERE spender = ?", Long.class, spender) / 1_000;
    }

    @Test
    void theRealCostReplacesTheGuess() {
        AiBudget budget = server("1", "1");
        AiBudget.Hold hold = budget.reserve("ann@example.com", 1_000);
        assertEquals(PER_CALL, spentTokens(AiBudget.WHOLE_APP));
        budget.settle(hold, 300, 20);
        assertEquals(320, spentTokens(AiBudget.WHOLE_APP));
        assertEquals(320, spentTokens(hold.spender()));
        assertEquals(300, jdbc.queryForObject("SELECT tokens_in FROM ai_spend WHERE spender = 'total'", Integer.class));
        assertEquals(20, jdbc.queryForObject("SELECT tokens_out FROM ai_spend WHERE spender = 'total'", Integer.class));

        budget.release(budget.reserve("ann@example.com", 1_000));
        assertEquals(320, spentTokens(AiBudget.WHOLE_APP), "a refused call costs nothing");
        assertFalse(hold.spender().contains("ann"), "the email is not stored");
    }

    @Test
    void onePersonCanOnlyUseTheirShare() {
        AiBudget a = server("1", "0.004");
        AiBudget b = server("1", "0.004");
        a.reserve("ann@example.com", 1_000);
        b.reserve("Ann@Example.com", 1_000);
        assertEquals(Reason.USER_DAILY_LIMIT, refused(a, "ann@example.com"));
        assertEquals(Reason.USER_DAILY_LIMIT, refused(b, "ann@example.com"), "the count is shared and survives a restart");
        assertDoesNotThrow(() -> a.reserve("bob@example.com", 1_000));
    }

    @Test
    void theWholeAppStopsAtItsLimitAndTheRefusedCallCostsNobody() {
        AiBudget budget = server("0.004", "0.004");
        AiBudget.Hold ann = budget.reserve("ann@example.com", 1_000);
        budget.reserve("bob@example.com", 1_000);
        assertEquals(Reason.APP_DAILY_LIMIT, refused(budget, "ann@example.com"));
        assertEquals(PER_CALL, spentTokens(ann.spender()));
        assertEquals(2 * PER_CALL, spentTokens(AiBudget.WHOLE_APP));
    }

    @Test
    void aNewDayStartsAtZero() {
        server("0.002", "0.002").reserve("ann@example.com", 1_000);
        assertEquals(Reason.USER_DAILY_LIMIT, refused(server("0.002", "0.002"), "ann@example.com"));
        now = Instant.parse("2027-01-01T00:00:00Z");
        assertDoesNotThrow(() -> server("0.002", "0.002").reserve("ann@example.com", 1_000));
    }

    @Test
    void callsMadeTogetherOnTwoServersNeverGoOver() throws Exception {
        List<AiBudget> servers = List.of(server("0.020", "1"), server("0.020", "1"));
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Boolean>> calls = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                AiBudget budget = servers.get(i % 2);
                String email = "user" + i % 5 + "@example.com";
                calls.add(pool.submit(() -> {
                    try {
                        budget.reserve(email, 1_000);
                        return true;
                    } catch (LlmException e) {
                        return false;
                    }
                }));
            }
            int allowed = 0;
            for (Future<Boolean> call : calls) {
                allowed += call.get() ? 1 : 0;
            }
            assertEquals(10, allowed);
            assertEquals(10 * PER_CALL, spentTokens(AiBudget.WHOLE_APP));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void withoutADatabaseThereIsNoCall() {
        JdbcTemplate down = mock(JdbcTemplate.class);
        when(down.update(anyString(), any(Object[].class))).thenThrow(new DataAccessResourceFailureException("down"));
        AiBudget budget = new AiBudget(down, ONE, ONE, ONE, ONE, Clock.fixed(now, ZoneOffset.UTC));
        assertEquals(Reason.BUDGET_UNKNOWN, refused(budget, "ann@example.com"));
    }

    @Test
    void zeroTurnsTheAiOffAndAFreePriceIsRefused() {
        assertEquals(Reason.APP_DAILY_LIMIT, refused(server("0", "1"), "ann@example.com"));
        assertThrows(IllegalArgumentException.class,
                () -> new AiBudget(jdbc, ONE, ONE, BigDecimal.ZERO, ONE, Clock.systemUTC()));
    }
}

package com.springboot.api.expensetracker.agent.llm;

import com.springboot.api.expensetracker.security.TokenHasher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;

/**
 * The most the AI may cost in a day (UTC), for the whole app and for each person.
 *
 * <p>Every paid call first sets aside a rough price, then swaps it for the real one once the token counts are back.
 * Setting it aside is one UPDATE that only works while there is room, so calls made at the same moment, on any number
 * of servers, can't all slip through on the last cent. If the count can't be read, the call isn't made.
 */
@Component
public class AiBudget {

    private static final Logger log = LoggerFactory.getLogger(AiBudget.class);

    static final String WHOLE_APP = "total";
    /** Answers are a few sentences. The real count replaces this guess. */
    static final long GUESSED_TOKENS_OUT = 1_000;
    private static final int KEEP_DAYS = 90;

    private final JdbcTemplate jdbc;
    private final long totalPerDay;
    private final long perUserPerDay;
    private final long tokenIn;
    private final long tokenOut;
    private final Clock clock;
    private volatile LocalDate lastCleanup;

    /** Money set aside for one call. */
    public record Hold(String spender, LocalDate day, long nanos) {
    }

    @Autowired
    public AiBudget(JdbcTemplate jdbc,
                    @Value("${app.ai-budget.total-usd-per-day:1.00}") BigDecimal totalUsd,
                    @Value("${app.ai-budget.user-usd-per-day:0.25}") BigDecimal userUsd,
                    @Value("${app.ai-budget.usd-per-million-tokens-in:0.10}") BigDecimal inUsd,
                    @Value("${app.ai-budget.usd-per-million-tokens-out:0.50}") BigDecimal outUsd) {
        this(jdbc, totalUsd, userUsd, inUsd, outUsd, Clock.systemUTC());
    }

    AiBudget(JdbcTemplate jdbc, BigDecimal totalUsd, BigDecimal userUsd, BigDecimal inUsd, BigDecimal outUsd, Clock clock) {
        if (inUsd.signum() <= 0 || outUsd.signum() <= 0) {
            throw new IllegalArgumentException("AI_PRICE_IN and AI_PRICE_OUT must be above zero, or the AI budget would never run out");
        }
        this.jdbc = jdbc;
        this.totalPerDay = nanos(totalUsd, 1);
        this.perUserPerDay = nanos(userUsd, 1);
        this.tokenIn = nanos(inUsd, 1_000_000);
        this.tokenOut = nanos(outUsd, 1_000_000);
        this.clock = clock;
    }

    /**
     * Sets money aside before a call.
     *
     * @throws LlmException when the person or the app is out of money for today, or the count can't be read
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED) // never rolled back with, or locked by, the caller's work
    public Hold reserve(String userEmail, long guessedTokensIn) {
        Hold hold = new Hold(TokenHasher.sha256(TokenHasher.normalizeEmail(userEmail)), LocalDate.now(clock),
                guessedTokensIn * tokenIn + GUESSED_TOKENS_OUT * tokenOut);
        try {
            cleanUp(hold.day());
            addRow(hold.spender(), hold.day());
            addRow(WHOLE_APP, hold.day());
            if (!take(hold.spender(), hold, perUserPerDay)) {
                log.info("ai.budget_reached for=user");
                throw new LlmException(LlmException.Reason.USER_DAILY_LIMIT, "Daily AI budget of this user is used up", null);
            }
            if (!take(WHOLE_APP, hold, totalPerDay)) {
                add(hold.spender(), hold.day(), -hold.nanos(), 0, 0);
                log.warn("ai.budget_reached for=app");
                throw new LlmException(LlmException.Reason.APP_DAILY_LIMIT, "Daily AI budget of the app is used up", null);
            }
            return hold;
        } catch (DataAccessException e) {
            log.warn("AI call not made because its budget couldn't be checked: {}", e.getClass().getSimpleName());
            throw new LlmException(LlmException.Reason.BUDGET_UNKNOWN, "AI budget couldn't be checked", e);
        }
    }

    /** Swaps the rough price for the real one. If this fails, the rough price stays counted. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void settle(Hold hold, long tokensIn, long tokensOut) {
        correct(hold, tokensIn, tokensOut);
    }

    /** Gives the money back after a call the provider refused, which it doesn't charge for. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void release(Hold hold) {
        correct(hold, 0, 0);
    }

    private void correct(Hold hold, long tokensIn, long tokensOut) {
        long difference = tokensIn * tokenIn + tokensOut * tokenOut - hold.nanos();
        try {
            add(hold.spender(), hold.day(), difference, tokensIn, tokensOut);
            add(WHOLE_APP, hold.day(), difference, tokensIn, tokensOut);
        } catch (DataAccessException e) {
            log.warn("Real AI cost not saved, the estimate stays counted: {}", e.getClass().getSimpleName());
        }
    }

    /** Check and add in one step. */
    private boolean take(String spender, Hold hold, long limit) {
        return jdbc.update("UPDATE ai_spend SET spent_nanos = spent_nanos + ? WHERE spender = ? AND spend_day = ? AND spent_nanos <= ?",
                hold.nanos(), spender, hold.day(), limit - hold.nanos()) == 1;
    }

    private void add(String spender, LocalDate day, long nanos, long tokensIn, long tokensOut) {
        jdbc.update("UPDATE ai_spend SET spent_nanos = spent_nanos + ?, tokens_in = tokens_in + ?, tokens_out = tokens_out + ? "
                + "WHERE spender = ? AND spend_day = ?", nanos, tokensIn, tokensOut, spender, day);
    }

    private void addRow(String spender, LocalDate day) {
        Integer rows = jdbc.queryForObject("SELECT COUNT(*) FROM ai_spend WHERE spender = ? AND spend_day = ?", Integer.class, spender, day);
        if (rows != null && rows > 0) {
            return;
        }
        try {
            jdbc.update("INSERT INTO ai_spend (spender, spend_day, spent_nanos, tokens_in, tokens_out) VALUES (?, ?, 0, 0, 0)", spender, day);
        } catch (DuplicateKeyException anotherCallWasFirst) {
            // The row is there, which is all that matters.
        }
    }

    private void cleanUp(LocalDate today) {
        if (today.equals(lastCleanup)) {
            return;
        }
        jdbc.update("DELETE FROM ai_spend WHERE spend_day < ?", today.minusDays(KEEP_DAYS));
        lastCleanup = today;
    }

    private static long nanos(BigDecimal usd, long per) {
        return usd.movePointRight(9).divide(BigDecimal.valueOf(per), 0, RoundingMode.CEILING).longValueExact();
    }
}

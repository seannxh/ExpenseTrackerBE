package com.springboot.api.expensetracker.agent.llm;

/** Provider failure, classified so the agent can show the user an accurate, safe message. */
public class LlmException extends RuntimeException {

    public enum Reason {
        /** Account has no credit left (OpenAI 429 insufficient_quota). */
        QUOTA_EXHAUSTED,
        /** Temporarily rate limited by the provider (429). */
        RATE_LIMITED,
        /** API key rejected (401/403). */
        AUTHENTICATION,
        /** Request rejected, e.g. model not available to this key (4xx). */
        REJECTED,
        /** Timeout, network error or provider 5xx. */
        UNAVAILABLE,
        /** This person used up their share of today's AI budget. Nothing was sent. */
        USER_DAILY_LIMIT,
        /** The whole app used up today's AI budget. Nothing was sent. */
        APP_DAILY_LIMIT,
        /** The budget couldn't be read, so the call wasn't made. */
        BUDGET_UNKNOWN
    }

    private final Reason reason;

    public LlmException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}

package com.springboot.api.expensetracker.community;

/** Why someone reported a post. Matches the moderation rules in the community plan. */
public enum ReportReason {
    SPAM,
    SCAM_OR_FAKE,
    HARASSMENT_OR_HATE,
    PERSONAL_INFO,
    ILLEGAL,
    OFF_TOPIC,
    OTHER
}

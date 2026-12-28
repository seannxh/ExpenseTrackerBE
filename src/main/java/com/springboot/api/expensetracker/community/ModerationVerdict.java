package com.springboot.api.expensetracker.community;

/** What the moderation agent (or a reviewer) decided about a post or reply. */
public enum ModerationVerdict {
    /** Goes live. */
    ALLOW,
    /** Hidden until a reviewer decides. */
    HOLD,
    /** Hidden and logged; a reviewer can still restore it. */
    REMOVE
}

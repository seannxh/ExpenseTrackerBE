package com.springboot.api.expensetracker.social;

/** How the caller stands with another person, from the caller's side. */
public enum Relationship {
    SELF,
    NONE,
    /** The caller sent a request that's still waiting. */
    REQUEST_SENT,
    /** The other person sent the caller a request. */
    REQUEST_RECEIVED,
    FRIENDS,
    /** The caller blocked them. (Being blocked looks like the person doesn't exist.) */
    BLOCKED
}

package com.springboot.api.expensetracker.profile;

/** How the viewer and the profile's owner follow each other. Only SELF and MUTUAL can see the profile. */
public enum FollowStatus {
    SELF,
    MUTUAL,
    FOLLOWS_YOU,
    YOU_FOLLOW,
    NONE;

    public boolean canSeeProfile() {
        return this == SELF || this == MUTUAL;
    }
}

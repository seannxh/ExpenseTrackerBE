package com.springboot.api.expensetracker.social;

import java.util.List;

/** One page of followers or following, newest first. Each person carries whether the caller follows them. */
public record FollowListResponse(List<Entry> people, int page, boolean last) {

    public record Entry(String username, boolean iFollow) {
    }
}

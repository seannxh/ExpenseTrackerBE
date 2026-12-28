package com.springboot.api.expensetracker.social;

import java.util.List;

/** The caller's requests inbox: requests waiting on them, and their own requests waiting on others. */
public record FriendRequestsResponse(List<PersonResponse> incoming, List<PersonResponse> outgoing) {
}

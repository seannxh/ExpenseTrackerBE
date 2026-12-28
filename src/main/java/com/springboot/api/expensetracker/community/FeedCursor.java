package com.springboot.api.expensetracker.community;

import com.springboot.api.expensetracker.exception.ApiException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

/**
 * Where a feed page ended: the sort it belongs to, and the last item's sort keys. Opaque to the app (base64url), so
 * the server can change what goes in it. A cursor from one sort can't be used with another.
 *
 * @param score only for the Top sort
 * @param time  the post's createdAt, or the save's createdAt for Saved
 * @param id    the post's id, or the save's id for Saved
 */
record FeedCursor(String kind, int score, Instant time, long id) {

    static final String NEW = "n", TOP = "t", SAVED = "s";

    String encode() {
        String raw = kind + "|" + score + "|" + time + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /** Null for no cursor (the first page). 400 for a cursor that is malformed or from another sort. */
    static FeedCursor decode(String cursor, String expectedKind) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor.trim()), StandardCharsets.UTF_8);
            String[] parts = raw.split("\\|");
            if (parts.length != 4 || !parts[0].equals(expectedKind)) {
                throw new IllegalArgumentException();
            }
            return new FeedCursor(parts[0], Integer.parseInt(parts[1]), Instant.parse(parts[2]), Long.parseLong(parts[3]));
        } catch (RuntimeException e) {
            throw ApiException.badRequest("That feed position isn't valid anymore. Reload the feed.");
        }
    }
}

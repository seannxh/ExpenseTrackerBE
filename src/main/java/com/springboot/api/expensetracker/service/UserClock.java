package com.springboot.api.expensetracker.service;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;

/** Today's date where the user is. An absent or unknown zone falls back to the server's. */
public final class UserClock {

    private UserClock() {
    }

    public static LocalDate today(String timezone, Clock clock) {
        try {
            return timezone == null || timezone.isBlank() ? LocalDate.now(clock)
                    : LocalDate.now(clock.withZone(ZoneId.of(timezone.trim())));
        } catch (DateTimeException e) {
            return LocalDate.now(clock);
        }
    }
}

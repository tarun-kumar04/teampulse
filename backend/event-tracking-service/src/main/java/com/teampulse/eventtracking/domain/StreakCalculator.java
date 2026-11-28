package com.teampulse.eventtracking.domain;

import com.teampulse.eventtracking.api.ActivityResponses.Streak;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Each completion keeps its own local day. Duplicate days count once, independent of arrival order. */
public final class StreakCalculator {
    private StreakCalculator() { }

    public record Day(LocalDate date, String timeZone) { }

    /** Days must be distinct and ascending; the latest day's most recent completion supplies its zone. */
    public static Streak calculate(UUID streakId, List<Day> days, Instant now) {
        if (days.isEmpty()) return new Streak(streakId, 0, 0, null, null);
        int run = 0;
        int best = 0;
        LocalDate previous = null;
        for (Day day : days) {
            run = previous != null && previous.plusDays(1).equals(day.date()) ? run + 1 : 1;
            best = Math.max(best, run);
            previous = day.date();
        }
        Day latest = days.get(days.size() - 1);
        LocalDate today = now.atZone(ZoneId.of(latest.timeZone())).toLocalDate();
        int current = latest.date().equals(today) || latest.date().equals(today.minusDays(1)) ? run : 0;
        return new Streak(streakId, current, best, latest.date(), latest.timeZone());
    }
}
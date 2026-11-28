package com.teampulse.eventtracking;

import static org.assertj.core.api.Assertions.assertThat;

import com.teampulse.eventtracking.domain.StreakCalculator;
import com.teampulse.eventtracking.domain.StreakCalculator.Day;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StreakCalculatorTest {
    private static final UUID ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-03-09T00:30:00Z");

    @Test
    void emptyAndBrokenRuns() {
        var empty = StreakCalculator.calculate(ID, List.of(), NOW);
        assertThat(empty.currentCount()).isZero();
        assertThat(empty.bestCount()).isZero();
        assertThat(empty.latestDay()).isNull();

        var streak = StreakCalculator.calculate(ID, List.of(day("2026-03-01", "UTC"),
                day("2026-03-02", "UTC"), day("2026-03-03", "UTC"),
                day("2026-03-07", "UTC"), day("2026-03-08", "UTC")), NOW);
        assertThat(streak.currentCount()).isEqualTo(2);
        assertThat(streak.bestCount()).isEqualTo(3);
    }

    @Test
    void latestDayZoneDeterminesTodayAcrossMidnightAndDst() {
        var west = StreakCalculator.calculate(ID, List.of(day("2026-03-07", "America/Los_Angeles"),
                day("2026-03-08", "America/Los_Angeles")), NOW);
        assertThat(west.currentCount()).isEqualTo(2); // still March 8 after the DST change
        assertThat(west.timeZone()).isEqualTo("America/Los_Angeles");
        var east = StreakCalculator.calculate(ID, List.of(day("2026-03-07", "Asia/Tokyo")), NOW);
        assertThat(east.currentCount()).isZero();
        assertThat(east.bestCount()).isEqualTo(1);
    }

    private static Day day(String date, String zone) {
        return new Day(LocalDate.parse(date), zone);
    }
}
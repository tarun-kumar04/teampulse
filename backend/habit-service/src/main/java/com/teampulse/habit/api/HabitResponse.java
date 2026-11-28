package com.teampulse.habit.api;

import com.teampulse.habit.domain.Habit;

import java.time.Instant;
import java.util.UUID;

public record HabitResponse(
        UUID habitId,
        UUID ownerEmployeeId,
        String title,
        String activityType,
        String cadence,
        String visibility,
        Instant createdAt,
        Instant updatedAt) {

    public static HabitResponse from(Habit habit, boolean teamShared) {
        return new HabitResponse(
                habit.getHabitId(),
                habit.getOwnerEmployeeId(),
                habit.getTitle(),
                habit.getActivityType(),
                habit.getCadence(),
                teamShared ? "TEAM_SHARED" : "PRIVATE",
                habit.getCreatedAt(),
                habit.getUpdatedAt());
    }
}

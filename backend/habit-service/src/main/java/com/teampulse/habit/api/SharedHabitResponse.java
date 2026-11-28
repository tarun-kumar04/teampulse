package com.teampulse.habit.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.teampulse.habit.domain.HabitShare;
import com.teampulse.habit.domain.SharedHabitField;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SharedHabitResponse(UUID habitId, UUID teamId, String visibility,
                                 List<SharedHabitField> sharedFields,
                                 String title, String activityType, String cadence,
                                 Instant sharedAt, Instant updatedAt) {

    public static SharedHabitResponse from(HabitShare share) {
        var habit = share.getHabit();
        var fields = HabitShareResponse.orderedFields(share);
        return new SharedHabitResponse(habit.getHabitId(), share.getTeamId(), "TEAM_SHARED", fields,
                fields.contains(SharedHabitField.TITLE) ? habit.getTitle() : null,
                fields.contains(SharedHabitField.ACTIVITY_TYPE) ? habit.getActivityType() : null,
                fields.contains(SharedHabitField.CADENCE) ? habit.getCadence() : null,
                share.getGrantedAt(), habit.getUpdatedAt());
    }
}
package com.teampulse.habit.api;

import com.teampulse.habit.domain.HabitShare;
import com.teampulse.habit.domain.SharedHabitField;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record HabitShareResponse(UUID shareId, UUID habitId, UUID teamId,
                                 List<SharedHabitField> sharedFields,
                                 Instant grantedAt, Instant updatedAt) {

    public static HabitShareResponse from(HabitShare share) {
        return new HabitShareResponse(share.getShareId(), share.getHabit().getHabitId(), share.getTeamId(),
                orderedFields(share), share.getGrantedAt(), share.getUpdatedAt());
    }

    public static List<SharedHabitField> orderedFields(HabitShare share) {
        return List.of(SharedHabitField.values()).stream()
                .filter(share.getSharedFields()::contains)
                .toList();
    }
}
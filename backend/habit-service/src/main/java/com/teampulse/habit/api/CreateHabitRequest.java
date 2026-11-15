package com.teampulse.habit.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateHabitRequest(
        @NotBlank @Size(max = 120) String title,
        @NotBlank @Size(max = 64) String activityType,
        @NotBlank @Size(max = 32) String cadence) {

        public CreateHabitRequest {
                title = title == null ? null : title.trim();
                activityType = activityType == null ? null : activityType.trim();
                cadence = cadence == null ? null : cadence.trim();
        }
}

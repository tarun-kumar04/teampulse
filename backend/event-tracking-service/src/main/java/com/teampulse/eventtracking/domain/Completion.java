package com.teampulse.eventtracking.domain;

import com.teampulse.eventtracking.api.ActivityResponses.Activity;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record Completion(UUID completionId, UUID employeeId, String idempotencyKey, String activityType,
                         Instant completionTime, String timeZone, LocalDate completionDay, UUID habitId,
                         UUID challengeId, UUID teamId, String sharingScope, UUID eventId,
                         UUID correlationId, Instant createdAt) {
    public Activity response() {
        return new Activity(completionId, eventId, correlationId, activityType, completionTime, timeZone, completionDay,
                habitId, challengeId, teamId, sharingScope, createdAt);
    }
}
package com.teampulse.eventtracking.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ActivityResponses {
    private ActivityResponses() { }

    public record Activity(UUID completionId, UUID eventId, UUID correlationId, String activityType, Instant completionTime,
                           String timeZone, LocalDate completionDay, UUID habitId, UUID challengeId,
                           UUID teamId, String sharingScope, Instant createdAt) { }
    public record History(List<Activity> items, int limit, int offset) { }
    public record Streak(UUID streakId, int currentCount, int bestCount, LocalDate latestDay, String timeZone) { }
}
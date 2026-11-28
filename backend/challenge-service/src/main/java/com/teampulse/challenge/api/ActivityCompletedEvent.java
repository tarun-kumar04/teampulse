package com.teampulse.challenge.api;

import java.time.Instant;
import java.util.UUID;

/** Challenge-owned consumer contract for ActivityCompleted.v1 detail. */
public record ActivityCompletedEvent(UUID eventId, Integer eventVersion, UUID correlationId, Instant occurredAt,
                                     UUID aggregateId, Long aggregateVersion, UUID completionId, UUID employeeId,
                                     String activityType, Instant completionTime, UUID habitId, UUID challengeId,
                                     UUID teamId, String sharingScope) { }

package com.teampulse.habit.domain;

import java.time.Instant;
import java.util.UUID;

public record EmployeeDeactivatedEvent(UUID eventId, UUID correlationId, UUID employeeId, Instant deactivatedAt,
                                       Long lifecycleGeneration) {
}
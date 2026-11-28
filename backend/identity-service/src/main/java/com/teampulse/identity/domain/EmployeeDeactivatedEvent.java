package com.teampulse.identity.domain;

import java.time.Instant;
import java.util.UUID;

public record EmployeeDeactivatedEvent(UUID eventId, int eventVersion, UUID correlationId, Instant occurredAt,
                                       String aggregateId, long aggregateVersion, UUID employeeId,
                                       Instant deactivatedAt, long membershipVersion, long lifecycleGeneration) {
}

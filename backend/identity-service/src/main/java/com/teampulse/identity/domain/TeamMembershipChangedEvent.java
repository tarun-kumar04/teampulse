package com.teampulse.identity.domain;

import java.time.Instant;
import java.util.UUID;

public record TeamMembershipChangedEvent(UUID eventId, int eventVersion, UUID correlationId, Instant occurredAt,
                                         String aggregateId, long aggregateVersion, UUID employeeId, UUID teamId,
                                         Change change, long membershipVersion) {
    public enum Change { ADDED, REMOVED }
}

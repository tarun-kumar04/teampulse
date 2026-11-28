package com.teampulse.habit.domain;

import java.util.UUID;

public record TeamMembershipChangedEvent(UUID eventId, UUID correlationId, UUID employeeId, UUID teamId,
                                         Change change, long membershipVersion) {

    public enum Change {
        ADDED,
        REMOVED
    }
}
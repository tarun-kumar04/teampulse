package com.teampulse.eventtracking.api;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import java.time.Instant;
import java.util.UUID;

/** No free text, employee identity, or arbitrary device payload is accepted. */
public record ActivityRequest(String activityType, Instant completionTime, String timeZone,
                              UUID habitId, UUID challengeId, UUID teamId, String sharingScope) {
    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported request field.");
    }
}
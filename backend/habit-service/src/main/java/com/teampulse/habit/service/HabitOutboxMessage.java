package com.teampulse.habit.service;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record HabitOutboxMessage(UUID eventId, String eventType, String aggregateType, UUID aggregateId,
                                 long aggregateVersion, int eventVersion, UUID correlationId,
                                 Instant occurredAt, JsonNode payload) {
}
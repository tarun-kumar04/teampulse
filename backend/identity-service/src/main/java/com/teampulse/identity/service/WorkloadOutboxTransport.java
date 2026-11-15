package com.teampulse.identity.service;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

@FunctionalInterface
public interface WorkloadOutboxTransport {
    void publish(UUID eventId, String eventType, String aggregateType, String aggregateId,
                 long aggregateVersion, UUID correlationId, Instant occurredAt, JsonNode payload);
}

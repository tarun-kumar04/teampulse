package com.teampulse.challenge.service;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.UUID;

/** Transport port for committed outbox events; eventId remains the application idempotency key. */
public interface OutboxPublisher {
    void publish(Message message);

    record Message(UUID eventId, String source, String detailType, JsonNode detail) { }
}
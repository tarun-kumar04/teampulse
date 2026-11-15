package com.teampulse.eventtracking.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;

/** Transport port only: implementations must preserve eventId and publish after the database commit. */
public interface OutboxPublisher {
    void publish(Message message);

    record Message(UUID eventId, String source, String detailType, JsonNode detail) { }
}
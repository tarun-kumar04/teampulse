package com.teampulse.habit.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.habit.domain.Habit;
import com.teampulse.habit.domain.HabitOutboxEvent;
import com.teampulse.habit.domain.HabitShare;
import com.teampulse.habit.domain.SharedHabitField;
import com.teampulse.habit.repository.HabitOutboxRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class HabitLifecycleEventWriter {

    private final HabitOutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public HabitLifecycleEventWriter(HabitOutboxRepository outboxRepository, ObjectMapper objectMapper) {
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    public void habitCreated(Habit habit, UUID correlationId) {
        long version = habit.getAggregateVersion();
        Map<String, Object> payload = commonPayload(habit, version, habit.getCreatedAt(), correlationId);
        payload.put("habitId", habit.getHabitId());
        payload.put("ownerEmployeeId", habit.getOwnerEmployeeId());
        payload.put("sharingScope", "PRIVATE");
        persist(habit, version, "HabitCreated.v1", habit.getCreatedAt(), payload);
    }

    public void sharingChanged(HabitShare share, String change, List<SharedHabitField> fields,
                               Instant occurredAt, UUID correlationId) {
        Habit habit = share.getHabit();
        long version = habit.incrementAggregateVersion();
        Map<String, Object> payload = commonPayload(habit, version, occurredAt, correlationId);
        payload.put("shareId", share.getShareId());
        payload.put("habitId", habit.getHabitId());
        payload.put("teamId", share.getTeamId());
        payload.put("change", change);
        payload.put("sharedFields", fields.stream().map(Enum::name).toList());
        persist(habit, version, "HabitSharingChanged.v1", occurredAt, payload);
    }

    public void habitDeleted(Habit habit, Instant deletedAt, UUID correlationId) {
        long version = habit.incrementAggregateVersion();
        Map<String, Object> payload = commonPayload(habit, version, deletedAt, correlationId);
        payload.put("habitId", habit.getHabitId());
        payload.put("deletedAt", deletedAt.toString());
        persist(habit, version, "HabitDeleted.v1", deletedAt, payload);
    }

    private Map<String, Object> commonPayload(Habit habit, long version, Instant occurredAt, UUID correlationId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", UUID.randomUUID());
        payload.put("eventVersion", 1);
        payload.put("correlationId", correlationId);
        payload.put("occurredAt", occurredAt.toString());
        payload.put("aggregateId", habit.getHabitId());
        payload.put("aggregateVersion", version);
        return payload;
    }

    private void persist(Habit habit, long version, String eventType, Instant occurredAt,
                         Map<String, Object> payload) {
        JsonNode json = objectMapper.valueToTree(payload);
        UUID eventId = UUID.fromString(json.get("eventId").asText());
        UUID correlationId = UUID.fromString(json.get("correlationId").asText());
        outboxRepository.save(new HabitOutboxEvent(eventId, "HABIT", habit.getHabitId(), version,
                eventType, 1, correlationId, occurredAt, json));
    }
}
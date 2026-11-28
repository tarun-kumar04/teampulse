package com.teampulse.habit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.habit.domain.Habit;
import com.teampulse.habit.domain.HabitOutboxEvent;
import com.teampulse.habit.repository.HabitOutboxRepository;
import com.teampulse.habit.service.HabitLifecycleEventWriter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class HabitLifecycleEventWriterTest {

    @Test
    void writesMinimalHabitCreatedContractWithInitialAggregateVersion() {
        HabitOutboxRepository repository = mock(HabitOutboxRepository.class);
        HabitLifecycleEventWriter writer = new HabitLifecycleEventWriter(repository, new ObjectMapper());
        UUID habitId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-11-20T12:00:00Z");
        Habit habit = new Habit(habitId, ownerId, "Private title", "WALKING", "DAILY", createdAt);

        writer.habitCreated(habit, correlationId);

        ArgumentCaptor<HabitOutboxEvent> captor = ArgumentCaptor.forClass(HabitOutboxEvent.class);
        verify(repository).save(captor.capture());
        HabitOutboxEvent outbox = captor.getValue();
        JsonNode detail = outbox.getPayload();
        Set<String> fields = new HashSet<>();
        detail.fieldNames().forEachRemaining(fields::add);

        assertThat(outbox.getEventType()).isEqualTo("HabitCreated.v1");
        assertThat(outbox.getAggregateType()).isEqualTo("HABIT");
        assertThat(outbox.getAggregateId()).isEqualTo(habitId);
        assertThat(outbox.getAggregateVersion()).isEqualTo(1);
        assertThat(outbox.getEventVersion()).isEqualTo(1);
        assertThat(outbox.getOccurredAt()).isEqualTo(createdAt);
        assertThat(detail.path("eventId").asText()).isEqualTo(outbox.getEventId().toString());
        assertThat(detail.path("eventVersion").asInt()).isEqualTo(1);
        assertThat(detail.path("correlationId").asText()).isEqualTo(correlationId.toString());
        assertThat(detail.path("occurredAt").asText()).isEqualTo(createdAt.toString());
        assertThat(detail.path("aggregateId").asText()).isEqualTo(habitId.toString());
        assertThat(detail.path("aggregateVersion").asLong()).isEqualTo(1);
        assertThat(detail.path("habitId").asText()).isEqualTo(habitId.toString());
        assertThat(detail.path("ownerEmployeeId").asText()).isEqualTo(ownerId.toString());
        assertThat(detail.path("sharingScope").asText()).isEqualTo("PRIVATE");
        assertThat(fields).containsExactlyInAnyOrder("eventId", "eventVersion", "correlationId", "occurredAt",
                "aggregateId", "aggregateVersion", "habitId", "ownerEmployeeId", "sharingScope");
    }
}
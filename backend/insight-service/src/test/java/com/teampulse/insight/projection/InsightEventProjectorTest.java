package com.teampulse.insight.projection;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InsightEventProjectorTest {
    private InMemoryInsightProjectionStore store;
    private InsightEventProjector projector;
    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID employee = UUID.randomUUID();
    private final UUID streak = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        store = new InMemoryInsightProjectionStore();
        projector = new InsightEventProjector(store, mapper);
    }

    @Test
    void deduplicatesEventIdsAndIgnoresStaleAggregateVersions() throws Exception {
        String eventId = UUID.randomUUID().toString();
        assertThat(projector.process(streakEvent(eventId, 2, 8))).isEqualTo(ApplyResult.APPLIED);
        assertThat(projector.process(streakEvent(eventId, 2, 8))).isEqualTo(ApplyResult.DUPLICATE);
        assertThat(projector.process(streakEvent(UUID.randomUUID().toString(), 1, 3))).isEqualTo(ApplyResult.STALE);
        var result = store.findByPartition("EMPLOYEE#" + employee, "STREAK#");
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().path("currentCount").asInt()).isEqualTo(8);
    }

    @Test
    void rejectsUnknownSourceAndInvalidEnvelope() throws Exception {
        InsightEvent event = new InsightEvent("com.teampulse.challenge", "StreakUpdated.v1",
                mapper.readTree(streakEvent(UUID.randomUUID().toString(), 1, 1).detail().toString()));
        assertThatThrownBy(() -> projector.process(event)).isInstanceOf(EventRejectedException.class);
        var invalid = mapper.readTree("{\"eventId\":\"bad\"}");
        assertThatThrownBy(() -> projector.process(new InsightEvent("com.teampulse.eventtracking", "StreakUpdated.v1", invalid)))
                .isInstanceOf(EventRejectedException.class);
    }

    private InsightEvent streakEvent(String eventId, long version, long count) throws Exception {
        String json = """
                {"eventId":"%s","eventVersion":1,"correlationId":"%s","occurredAt":"%s",
                 "aggregateId":"%s","aggregateVersion":%d,"employeeId":"%s","streakId":"%s",
                 "currentCount":%d,"bestCount":%d,"triggerCompletionId":"%s"}
                """.formatted(eventId, UUID.randomUUID(), Instant.now(), streak, version,
                employee, streak, count, count, UUID.randomUUID());
        return new InsightEvent("com.teampulse.eventtracking", "StreakUpdated.v1", mapper.readTree(json));
    }
}

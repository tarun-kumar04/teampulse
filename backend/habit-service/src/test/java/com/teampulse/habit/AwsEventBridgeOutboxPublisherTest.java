package com.teampulse.habit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.habit.service.AwsEventBridgeOutboxPublisher;
import com.teampulse.habit.service.HabitOutboxMessage;
import com.teampulse.habit.service.OutboxPublishException;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResponse;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResultEntry;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AwsEventBridgeOutboxPublisherTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void publishesPersistedPayloadWithHabitSourceAndConfiguredBus() throws Exception {
        EventBridgeClient client = mock(EventBridgeClient.class);
        when(client.putEvents(any(PutEventsRequest.class))).thenReturn(PutEventsResponse.builder()
                .failedEntryCount(0)
                .build());
        UUID eventId = UUID.randomUUID();
        var payload = objectMapper.createObjectNode()
                .put("eventId", eventId.toString())
                .put("eventVersion", 1)
                .put("habitId", UUID.randomUUID().toString());
        HabitOutboxMessage message = new HabitOutboxMessage(eventId, "HabitDeleted.v1", "HABIT",
                UUID.randomUUID(), 2, 1, UUID.randomUUID(), Instant.parse("2026-11-18T12:00:00Z"), payload);

        new AwsEventBridgeOutboxPublisher(client, objectMapper, "team-pulse-events").publish(message);

        var captor = org.mockito.ArgumentCaptor.forClass(PutEventsRequest.class);
        verify(client).putEvents(captor.capture());
        var entry = captor.getValue().entries().getFirst();
        assertThat(entry.eventBusName()).isEqualTo("team-pulse-events");
        assertThat(entry.source()).isEqualTo("com.teampulse.habit");
        assertThat(entry.detailType()).isEqualTo("HabitDeleted.v1");
        assertThat(objectMapper.readTree(entry.detail()).get("eventId").asText()).isEqualTo(eventId.toString());
        assertThat(objectMapper.readTree(entry.detail()).get("habitId").asText())
                .isEqualTo(payload.get("habitId").asText());
    }

    @Test
    void marksThrottlingResponseRetryable() {
        EventBridgeClient client = mock(EventBridgeClient.class);
        when(client.putEvents(any(PutEventsRequest.class))).thenReturn(failedResponse("ThrottlingException"));

        assertThatThrownBy(() -> publisher(client).publish(message()))
                .isInstanceOf(OutboxPublishException.class)
                .satisfies(failure -> assertThat(((OutboxPublishException) failure).retryable()).isTrue());
    }

    @Test
    void marksInvalidEventResponseNonRetryable() {
        EventBridgeClient client = mock(EventBridgeClient.class);
        when(client.putEvents(any(PutEventsRequest.class))).thenReturn(failedResponse("MalformedDetail"));

        assertThatThrownBy(() -> publisher(client).publish(message()))
                .isInstanceOf(OutboxPublishException.class)
                .satisfies(failure -> assertThat(((OutboxPublishException) failure).retryable()).isFalse());
    }

    private AwsEventBridgeOutboxPublisher publisher(EventBridgeClient client) {
        return new AwsEventBridgeOutboxPublisher(client, objectMapper, "default");
    }

    private HabitOutboxMessage message() {
        UUID eventId = UUID.randomUUID();
        return new HabitOutboxMessage(eventId, "HabitSharingChanged.v1", "HABIT", UUID.randomUUID(), 1,
                1, UUID.randomUUID(), Instant.parse("2026-11-18T12:00:00Z"),
                objectMapper.createObjectNode().put("eventId", eventId.toString()));
    }

    private static PutEventsResponse failedResponse(String errorCode) {
        return PutEventsResponse.builder()
                .failedEntryCount(1)
                .entries(PutEventsResultEntry.builder().errorCode(errorCode).build())
                .build();
    }
}
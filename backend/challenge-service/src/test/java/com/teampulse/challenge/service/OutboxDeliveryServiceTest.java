package com.teampulse.challenge.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.teampulse.challenge.domain.OutboxEventEntity;
import com.teampulse.challenge.repository.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxDeliveryServiceTest {
    private static final Instant NOW = Instant.parse("2026-01-15T12:00:00Z");
    private static final UUID EVENT_ID = UUID.fromString("323e4567-e89b-42d3-a456-426614174001");

    @Mock private OutboxEventRepository outbox;
    @Mock private OutboxPublisher publisher;
    private OutboxDeliveryService service;
    private OutboxEventEntity event;

    @BeforeEach
    void setUp() {
        service = new OutboxDeliveryService(outbox, publisher, Clock.fixed(NOW, ZoneOffset.UTC));
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode detail = mapper.createObjectNode();
        detail.put("eventId", EVENT_ID.toString());
        ObjectNode envelope = mapper.createObjectNode();
        envelope.put("source", "com.teampulse.challenge");
        envelope.put("detail-type", "ChallengeProgressUpdated.v1");
        envelope.set("detail", detail);
        event = new OutboxEventEntity(EVENT_ID, "CHALLENGE", "challenge:employee", 1,
                "ChallengeProgressUpdated.v1", UUID.randomUUID(), NOW, envelope);
    }

    @Test
    void publishesOnlySelectedOutboxEventAndMarksItDelivered() {
        when(outbox.findNextPendingEvent(NOW)).thenReturn(Optional.of(event));

        assertThat(service.dispatchNext()).isEqualTo(OutboxDeliveryService.DispatchResult.PUBLISHED);

        ArgumentCaptor<OutboxPublisher.Message> message = ArgumentCaptor.forClass(OutboxPublisher.Message.class);
        verify(publisher).publish(message.capture());
        assertThat(message.getValue().eventId()).isEqualTo(EVENT_ID);
        assertThat(message.getValue().detail().get("eventId").asText()).isEqualTo(EVENT_ID.toString());
        assertThat(event.getPublishedAt()).isEqualTo(NOW);
        assertThat(event.getAttemptCount()).isEqualTo(1);
    }

    @Test
    void schedulesRetryableFailureWithoutMarkingEventDelivered() {
        when(outbox.findNextPendingEvent(NOW)).thenReturn(Optional.of(event));
        doThrow(new OutboxPublishException("ThrottlingException", true, null)).when(publisher).publish(any());

        assertThat(service.dispatchNext()).isEqualTo(OutboxDeliveryService.DispatchResult.RETRY_SCHEDULED);

        assertThat(event.getPublishedAt()).isNull();
        assertThat(event.getAttemptCount()).isEqualTo(1);
        assertThat(event.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(1));
        assertThat(event.getTerminalFailureAt()).isNull();
        assertThat(event.getLastError()).isEqualTo("ThrottlingException");
    }

    @Test
    void retainsNonRetryableFailureForExplicitRequeue() {
        when(outbox.findNextPendingEvent(NOW)).thenReturn(Optional.of(event));
        doThrow(new OutboxPublishException("MalformedDetail", false, null)).when(publisher).publish(any());

        assertThat(service.dispatchNext()).isEqualTo(OutboxDeliveryService.DispatchResult.TERMINAL_FAILURE);
        assertThat(event.getPublishedAt()).isNull();
        assertThat(event.getTerminalFailureAt()).isEqualTo(NOW);

        when(outbox.findById(EVENT_ID)).thenReturn(Optional.of(event));
        assertThat(service.requeueTerminalFailure(EVENT_ID)).isTrue();
        assertThat(event.getEventId()).isEqualTo(EVENT_ID);
        assertThat(event.getTerminalFailureAt()).isNull();
        assertThat(event.getAttemptCount()).isZero();
        assertThat(event.getNextAttemptAt()).isEqualTo(NOW);
    }

    @Test
    void terminalizesRetryableFailureAfterMaximumAttempts() {
        for (int attempt = 0; attempt < OutboxDeliveryService.MAX_ATTEMPTS - 1; attempt++) {
            event.recordFailure(NOW, null, "ThrottlingException");
        }
        when(outbox.findNextPendingEvent(NOW)).thenReturn(Optional.of(event));
        doThrow(new OutboxPublishException("ThrottlingException", true, null)).when(publisher).publish(any());

        assertThat(service.dispatchNext()).isEqualTo(OutboxDeliveryService.DispatchResult.TERMINAL_FAILURE);
        assertThat(event.getAttemptCount()).isEqualTo(OutboxDeliveryService.MAX_ATTEMPTS);
        assertThat(event.getTerminalFailureAt()).isEqualTo(NOW);
        assertThat(event.getPublishedAt()).isNull();
    }
}
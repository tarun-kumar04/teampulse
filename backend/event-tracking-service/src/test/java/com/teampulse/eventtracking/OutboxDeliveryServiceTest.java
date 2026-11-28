package com.teampulse.eventtracking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.eventtracking.persistence.ActivityStore;
import com.teampulse.eventtracking.persistence.ActivityStore.PendingOutboxEvent;
import com.teampulse.eventtracking.service.OutboxDeliveryService;
import com.teampulse.eventtracking.service.OutboxPublishException;
import com.teampulse.eventtracking.service.OutboxPublisher;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class OutboxDeliveryServiceTest {
    private static final Instant NOW = Instant.parse("2026-03-09T12:00:00Z");
    private final ActivityStore store = mock(ActivityStore.class);
    private final OutboxPublisher publisher = mock(OutboxPublisher.class);
    private final UUID eventId = UUID.randomUUID();
    private OutboxDeliveryService delivery;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<Clock> clocks = mock(ObjectProvider.class);
        when(clocks.getIfAvailable(any())).thenReturn(Clock.fixed(NOW, ZoneOffset.UTC));
        delivery = new OutboxDeliveryService(store, publisher, clocks);
        when(store.findNextPendingEvent(NOW)).thenReturn(Optional.of(new PendingOutboxEvent(eventId,
                "com.teampulse.eventtracking", "StreakUpdated.v1", new ObjectMapper().createObjectNode(), 0)));
    }

    @Test
    void marksPublishedOnlyAfterPublisherAcceptsAndKeepsStableId() {
        assertThat(delivery.dispatchNext()).isEqualTo(OutboxDeliveryService.DispatchResult.PUBLISHED);
        verify(publisher).publish(argThat(message -> message.eventId().equals(eventId)
                && message.detailType().equals("StreakUpdated.v1")));
        verify(store).markEventPublished(eventId, NOW);
        verify(store, never()).recordEventFailure(any(), any(), any(), any());
    }

    @Test
    void schedulesRetryForRetryableFailure() {
        doThrow(new OutboxPublishException("ThrottlingException", true, null)).when(publisher).publish(any());

        assertThat(delivery.dispatchNext()).isEqualTo(OutboxDeliveryService.DispatchResult.RETRY_SCHEDULED);
        verify(store).recordEventFailure(eventId, NOW.plusSeconds(1), null, "ThrottlingException");
        verify(store, never()).markEventPublished(any(), any());
    }

    @Test
    void terminallyRecordsNonRetryableFailureWithoutMarkingPublished() {
        doThrow(new OutboxPublishException("MalformedDetail", false, null)).when(publisher).publish(any());

        assertThat(delivery.dispatchNext()).isEqualTo(OutboxDeliveryService.DispatchResult.TERMINAL_FAILURE);
        verify(store).recordEventFailure(eventId, NOW, NOW, "MalformedDetail");
        verify(store, never()).markEventPublished(any(), any());
    }

    @Test
    void terminatesAfterMaximumRetryableAttempts() {
        when(store.findNextPendingEvent(NOW)).thenReturn(Optional.of(new PendingOutboxEvent(eventId,
                "com.teampulse.eventtracking", "ActivityCompleted.v1", new ObjectMapper().createObjectNode(), 4)));
        doThrow(new OutboxPublishException("ThrottlingException", true, null)).when(publisher).publish(any());

        assertThat(delivery.dispatchNext()).isEqualTo(OutboxDeliveryService.DispatchResult.TERMINAL_FAILURE);
        verify(store).recordEventFailure(eventId, NOW, NOW, "ThrottlingException");
        verify(store, never()).markEventPublished(any(), any());
    }
}
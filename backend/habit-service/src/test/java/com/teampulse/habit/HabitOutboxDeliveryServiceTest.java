package com.teampulse.habit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.habit.domain.HabitOutboxEvent;
import com.teampulse.habit.repository.HabitOutboxRepository;
import com.teampulse.habit.service.HabitOutboxDeliveryService;
import com.teampulse.habit.service.HabitOutboxMessage;
import com.teampulse.habit.service.OutboxPublishException;
import com.teampulse.habit.service.OutboxDispatchResult;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HabitOutboxDeliveryServiceTest {

    @Test
    void retriesWithStableEventIdAndMovesExhaustedEventToTerminalState() {
        HabitOutboxRepository repository = mock(HabitOutboxRepository.class);
        Instant occurredAt = Instant.parse("2026-11-18T12:00:00Z");
        MutableClock clock = new MutableClock(occurredAt);
        UUID eventId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();
        var payload = new ObjectMapper().createObjectNode().put("eventId", eventId.toString());
        HabitOutboxEvent event = new HabitOutboxEvent(eventId, "HABIT", aggregateId, 3,
                "HabitSharingChanged.v1", 1, UUID.randomUUID(), occurredAt, payload);
        when(repository.findNextReady(any(), any(Pageable.class))).thenReturn(List.of(event));
        when(repository.findByIdForUpdate(eventId)).thenReturn(Optional.of(event));
        HabitOutboxDeliveryService service = new HabitOutboxDeliveryService(repository, clock);
    java.util.List<UUID> deliveredIds = new java.util.ArrayList<>();

        for (int attempt = 1; attempt <= HabitOutboxDeliveryService.MAX_ATTEMPTS; attempt++) {
            OutboxDispatchResult result = service.dispatchNext(message -> {
                deliveredIds.add(message.eventId());
                throw new IllegalStateException("transport failure");
            });
            assertThat(result).isEqualTo(attempt == HabitOutboxDeliveryService.MAX_ATTEMPTS
                    ? OutboxDispatchResult.TERMINAL_FAILURE : OutboxDispatchResult.RETRY_SCHEDULED);
            clock.set(event.getNextAttemptAt());
        }

        assertThat(event.getAttemptCount()).isEqualTo(HabitOutboxDeliveryService.MAX_ATTEMPTS);
        assertThat(event.getTerminalFailureAt()).isNotNull();
        assertThat(deliveredIds).containsOnly(eventId);
        assertThat(service.dispatchNext(message -> { })).isEqualTo(OutboxDispatchResult.NOTHING_READY);

        assertThat(service.requeueTerminalFailure(eventId)).isTrue();
        assertThat(service.dispatchNext(message -> deliveredIds.add(message.eventId())))
                .isEqualTo(OutboxDispatchResult.PUBLISHED);
        assertThat(deliveredIds).containsOnly(eventId);
        assertThat(event.getPublishedAt()).isEqualTo(clock.instant());
    }

    @Test
    void nonRetryableFailureIsRetainedAsTerminalOnFirstAttempt() {
        HabitOutboxRepository repository = mock(HabitOutboxRepository.class);
        Instant occurredAt = Instant.parse("2026-11-18T12:00:00Z");
        MutableClock clock = new MutableClock(occurredAt);
        UUID eventId = UUID.randomUUID();
        HabitOutboxEvent event = new HabitOutboxEvent(eventId, "HABIT", UUID.randomUUID(), 1,
                "HabitDeleted.v1", 1, UUID.randomUUID(), occurredAt,
                new ObjectMapper().createObjectNode().put("eventId", eventId.toString()));
        when(repository.findNextReady(any(), any(Pageable.class))).thenReturn(List.of(event));
        when(repository.findByIdForUpdate(eventId)).thenReturn(Optional.of(event));
        HabitOutboxDeliveryService service = new HabitOutboxDeliveryService(repository, clock);

        OutboxDispatchResult result = service.dispatchNext(message -> {
            throw new OutboxPublishException("MalformedDetail", false, null);
        });

        assertThat(result).isEqualTo(OutboxDispatchResult.TERMINAL_FAILURE);
        assertThat(event.getAttemptCount()).isEqualTo(1);
        assertThat(event.getTerminalFailureAt()).isEqualTo(occurredAt);
        assertThat(event.getLastError()).isEqualTo("MalformedDetail");
        assertThat(service.requeueTerminalFailure(eventId)).isTrue();
    }

    private static final class MutableClock extends Clock {
    private final AtomicReference<Instant> instant;
    private MutableClock(Instant initial) { instant = new AtomicReference<>(initial); }
    private void set(Instant value) { instant.set(value); }
    @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
    @Override public Clock withZone(ZoneId zone) { return this; }
    @Override public Instant instant() { return instant.get(); }
    }
}

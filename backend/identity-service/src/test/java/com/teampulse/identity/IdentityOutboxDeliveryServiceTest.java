package com.teampulse.identity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.identity.domain.IdentityOutboxEvent;
import com.teampulse.identity.repository.IdentityOutboxRepository;
import com.teampulse.identity.service.IdentityOutboxDeliveryService;
import com.teampulse.identity.service.OutboxPublishException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IdentityOutboxDeliveryServiceTest {

    @Test
    void boundedRetriesPreserveEventIdAndRequireExplicitRequeueAfterTerminalFailure() {
        IdentityOutboxRepository repository = mock(IdentityOutboxRepository.class);
        MutableClock clock = new MutableClock(Instant.parse("2026-11-19T10:00:00Z"));
        UUID eventId = UUID.randomUUID();
        IdentityOutboxEvent event = new IdentityOutboxEvent(eventId, "TEAM_MEMBERSHIP", "employee:team", 2,
                "TeamMembershipChanged.v1", UUID.randomUUID(), clock.instant(),
                new ObjectMapper().createObjectNode().put("eventId", eventId.toString()));
        when(repository.findNextPending(any())).thenAnswer(invocation -> event.getPublishedAt() == null
                && event.getTerminalFailureAt() == null
                && !event.getNextAttemptAt().isAfter(invocation.getArgument(0))
                ? Optional.of(event) : Optional.empty());
        when(repository.findForUpdate(eventId)).thenReturn(Optional.of(event));
        IdentityOutboxDeliveryService service = new IdentityOutboxDeliveryService(repository, clock);
        AtomicReference<UUID> delivered = new AtomicReference<>();

        for (int attempt = 1; attempt <= IdentityOutboxDeliveryService.MAX_ATTEMPTS; attempt++) {
            boolean found = service.dispatchNext((id, type, aggregate, aggregateId, version, correlation, occurred, payload) -> {
                delivered.set(id);
                throw new IllegalStateException("transport failure");
            });
            assertThat(found).isTrue();
            clock.set(event.getNextAttemptAt());
        }

        assertThat(event.getAttemptCount()).isEqualTo(5);
        assertThat(event.getTerminalFailureAt()).isNotNull();
        assertThat(delivered.get()).isEqualTo(eventId);
        assertThat(service.requeue(eventId)).isTrue();
        assertThat(service.dispatchNext((id, type, aggregate, aggregateId, version, correlation, occurred, payload) ->
                delivered.set(id))).isTrue();
        assertThat(delivered.get()).isEqualTo(eventId);
        assertThat(event.getPublishedAt()).isEqualTo(clock.instant());
        assertThat(event.getPayload().get("eventId").asText()).isEqualTo(eventId.toString());
        assertThat(event.getAggregateVersion()).isEqualTo(2L);
    }

    @Test
    void nonRetryableTransportFailureIsRetainedAsTerminalImmediately() {
        IdentityOutboxRepository repository = mock(IdentityOutboxRepository.class);
        MutableClock clock = new MutableClock(Instant.parse("2026-11-19T10:00:00Z"));
        UUID eventId = UUID.randomUUID();
        IdentityOutboxEvent event = new IdentityOutboxEvent(eventId, "EMPLOYEE", eventId.toString(), 4,
                "EmployeeDeactivated.v1", UUID.randomUUID(), clock.instant(),
                new ObjectMapper().createObjectNode().put("eventId", eventId.toString())
                        .put("lifecycleGeneration", 4));
        when(repository.findNextPending(any())).thenReturn(Optional.of(event));
        when(repository.findForUpdate(eventId)).thenReturn(Optional.of(event));
        IdentityOutboxDeliveryService service = new IdentityOutboxDeliveryService(repository, clock);

        assertThat(service.dispatchNext((id, type, aggregate, aggregateId, version, correlation, occurred, payload) -> {
            assertThat(id).isEqualTo(eventId);
            assertThat(payload.get("lifecycleGeneration").asLong()).isEqualTo(4L);
            throw new OutboxPublishException("INVALID_EVENT_DETAIL", false, null);
        })).isTrue();

        assertThat(event.getAttemptCount()).isEqualTo(1);
        assertThat(event.getTerminalFailureAt()).isEqualTo(clock.instant());
        assertThat(event.getLastError()).isEqualTo("INVALID_EVENT_DETAIL");
        assertThat(service.requeue(eventId)).isTrue();
        assertThat(event.getTerminalFailureAt()).isNull();
        assertThat(event.getAttemptCount()).isZero();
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

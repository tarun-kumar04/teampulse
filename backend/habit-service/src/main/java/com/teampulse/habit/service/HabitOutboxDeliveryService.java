package com.teampulse.habit.service;

import com.teampulse.habit.domain.HabitOutboxEvent;
import com.teampulse.habit.repository.HabitOutboxRepository;
import org.springframework.data.domain.PageRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
public class HabitOutboxDeliveryService {

    public static final int MAX_ATTEMPTS = 5;
    private static final Logger LOGGER = LoggerFactory.getLogger(HabitOutboxDeliveryService.class);

    private final HabitOutboxRepository repository;
    private final Clock clock;

    public HabitOutboxDeliveryService(HabitOutboxRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** The selected event remains locked until transport outcome is persisted. */
    @Transactional
    public OutboxDispatchResult dispatchNext(HabitOutboxTransport transport) {
        var ready = repository.findNextReady(clock.instant(), PageRequest.of(0, 1));
        if (ready.isEmpty()) {
            return OutboxDispatchResult.NOTHING_READY;
        }
        HabitOutboxEvent event = ready.getFirst();
        if (!event.isReadyAt(clock.instant())) {
            return OutboxDispatchResult.NOTHING_READY;
        }
        try {
            transport.publish(new HabitOutboxMessage(event.getEventId(), event.getEventType(),
                    event.getAggregateType(), event.getAggregateId(), event.getAggregateVersion(),
                    event.getEventVersion(), event.getCorrelationId(), event.getOccurredAt(), event.getPayload()));
            event.markPublished(clock.instant());
            return OutboxDispatchResult.PUBLISHED;
        } catch (RuntimeException failure) {
            boolean retryable = !(failure instanceof OutboxPublishException publishFailure)
                    || publishFailure.retryable();
            String safeError = failure instanceof OutboxPublishException publishFailure
                    ? publishFailure.failureCode() : failure.getClass().getSimpleName();
            if (safeError.length() > 512) {
                safeError = safeError.substring(0, 512);
            }
            event.recordAttemptFailure(clock.instant(), safeError, MAX_ATTEMPTS, retryable);
            if (event.getTerminalFailureAt() != null) {
                LOGGER.error("Outbox event entered terminal failure: eventId={}, type={}, aggregateVersion={}, attempts={}, errorType={}",
                        event.getEventId(), event.getEventType(), event.getAggregateVersion(),
                        event.getAttemptCount(), event.getLastError());
            }
            return event.getTerminalFailureAt() == null
                    ? OutboxDispatchResult.RETRY_SCHEDULED : OutboxDispatchResult.TERMINAL_FAILURE;
        }
    }

    /** Explicit operator recovery keeps the original event ID/payload and aggregate version. */
    @Transactional
    public boolean requeueTerminalFailure(UUID eventId) {
        return repository.findByIdForUpdate(eventId)
                .filter(event -> event.getTerminalFailureAt() != null && event.getPublishedAt() == null)
                .map(event -> {
                    event.requeueTerminalFailure(clock.instant());
                    return true;
                }).orElse(false);
    }
}
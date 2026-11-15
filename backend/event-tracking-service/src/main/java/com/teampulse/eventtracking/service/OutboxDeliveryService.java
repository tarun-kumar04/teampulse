package com.teampulse.eventtracking.service;

import com.teampulse.eventtracking.persistence.ActivityStore;
import com.teampulse.eventtracking.persistence.ActivityStore.PendingOutboxEvent;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "teampulse.eventbridge.enabled", havingValue = "true")
public class OutboxDeliveryService {
    public static final int MAX_ATTEMPTS = 5;
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxDeliveryService.class);

    private final ActivityStore store;
    private final OutboxPublisher publisher;
    private final Clock clock;

    public OutboxDeliveryService(ActivityStore store, OutboxPublisher publisher, ObjectProvider<Clock> clocks) {
        this.store = store;
        this.publisher = publisher;
        this.clock = clocks.getIfAvailable(Clock::systemUTC);
    }

    /** The row lock is held through publishing and outcome persistence, preventing concurrent sends. */
    @Transactional
    public DispatchResult dispatchNext() {
        var ready = store.findNextPendingEvent(clock.instant());
        if (ready.isEmpty()) return DispatchResult.NOTHING_READY;

        PendingOutboxEvent event = ready.get();
        try {
            publisher.publish(new OutboxPublisher.Message(event.eventId(), event.source(), event.detailType(), event.detail()));
            store.markEventPublished(event.eventId(), clock.instant());
            return DispatchResult.PUBLISHED;
        } catch (RuntimeException failure) {
            int attempt = event.attemptCount() + 1;
            boolean retryable = !(failure instanceof OutboxPublishException publishFailure) || publishFailure.retryable();
            boolean terminal = !retryable || attempt >= MAX_ATTEMPTS;
            Instant now = clock.instant();
            Instant retryAt = terminal ? now : now.plusSeconds(Math.min(300L, 1L << Math.min(attempt - 1, 8)));
                String safeError = failure instanceof OutboxPublishException publishFailure
                    ? publishFailure.failureCode() : "UNEXPECTED_PUBLISH_FAILURE";
                if (safeError.length() > 128) safeError = safeError.substring(0, 128);
            store.recordEventFailure(event.eventId(), retryAt, terminal ? now : null, safeError);
            if (terminal) {
                LOGGER.error("Outbox event entered terminal failure: eventId={}, type={}, attempts={}, errorCode={}",
                        event.eventId(), event.detailType(), attempt, safeError);
                return DispatchResult.TERMINAL_FAILURE;
            }
            return DispatchResult.RETRY_SCHEDULED;
        }
    }

    /** Explicit recovery retains the original event ID and payload. */
    @Transactional
    public boolean requeueTerminalFailure(java.util.UUID eventId) {
        return store.requeueTerminalEvent(eventId, clock.instant());
    }

    public enum DispatchResult { NOTHING_READY, PUBLISHED, RETRY_SCHEDULED, TERMINAL_FAILURE }
}
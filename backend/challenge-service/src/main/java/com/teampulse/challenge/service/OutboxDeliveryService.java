package com.teampulse.challenge.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.teampulse.challenge.domain.OutboxEventEntity;
import com.teampulse.challenge.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = "teampulse.eventbridge.enabled", havingValue = "true")
public class OutboxDeliveryService {
    public static final int MAX_ATTEMPTS = 5;
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxDeliveryService.class);

    private final OutboxEventRepository outbox;
    private final OutboxPublisher publisher;
    private final Clock clock;

    public OutboxDeliveryService(OutboxEventRepository outbox, OutboxPublisher publisher, Clock clock) {
        this.outbox = outbox;
        this.publisher = publisher;
        this.clock = clock;
    }

    /** Holds the selected row lock through delivery and outcome persistence to prevent duplicate worker claims. */
    @Transactional
    public DispatchResult dispatchNext() {
        Instant now = clock.instant();
        OutboxEventEntity event = outbox.findNextPendingEvent(now).orElse(null);
        if (event == null) return DispatchResult.NOTHING_READY;

        try {
            JsonNode envelope = event.getPayload();
            publisher.publish(new OutboxPublisher.Message(event.getEventId(), envelope.path("source").asText(),
                    envelope.path("detail-type").asText(), envelope.path("detail")));
            event.markPublished(clock.instant());
            return DispatchResult.PUBLISHED;
        } catch (RuntimeException failure) {
            int attempt = event.getAttemptCount() + 1;
            boolean retryable = !(failure instanceof OutboxPublishException publishFailure)
                    || publishFailure.retryable();
            boolean terminal = !retryable || attempt >= MAX_ATTEMPTS;
            Instant failedAt = clock.instant();
            Instant retryAt = terminal ? failedAt : failedAt.plusSeconds(Math.min(300L, 1L << Math.min(attempt - 1, 8)));
            String safeError = failure instanceof OutboxPublishException publishFailure
                    ? publishFailure.failureCode() : "UNEXPECTED_PUBLISH_FAILURE";
            if (safeError.length() > 128) safeError = safeError.substring(0, 128);
            event.recordFailure(retryAt, terminal ? failedAt : null, safeError);
            if (terminal) {
                LOGGER.error("Outbox event entered terminal failure: eventId={}, type={}, attempts={}, errorCode={}",
                        event.getEventId(), event.getEventType(), attempt, safeError);
                return DispatchResult.TERMINAL_FAILURE;
            }
            return DispatchResult.RETRY_SCHEDULED;
        }
    }

    /** Explicit recovery retains the original event ID and payload. */
    @Transactional
    public boolean requeueTerminalFailure(UUID eventId) {
        OutboxEventEntity event = outbox.findById(eventId).orElse(null);
        if (event == null || event.getPublishedAt() != null || event.getTerminalFailureAt() == null) return false;
        event.requeue(clock.instant());
        return true;
    }

    public enum DispatchResult { NOTHING_READY, PUBLISHED, RETRY_SCHEDULED, TERMINAL_FAILURE }
}
package com.teampulse.identity.service;

import com.teampulse.identity.domain.IdentityOutboxEvent;
import com.teampulse.identity.repository.IdentityOutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
public class IdentityOutboxDeliveryService {
    public static final int MAX_ATTEMPTS = 5;
    private static final Logger LOGGER = LoggerFactory.getLogger(IdentityOutboxDeliveryService.class);
    private final IdentityOutboxRepository repository;
    private final Clock clock;

    public IdentityOutboxDeliveryService(IdentityOutboxRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public boolean dispatchNext(WorkloadOutboxTransport transport) {
        IdentityOutboxEvent event = repository.findNextPending(clock.instant()).orElse(null);
        if (event == null) return false;
        try {
            transport.publish(event.getEventId(), event.getEventType(), event.getAggregateType(),
                    event.getAggregateId(), event.getAggregateVersion(), event.getCorrelationId(),
                    event.getOccurredAt(), event.getPayload());
            event.published(clock.instant());
        } catch (RuntimeException failure) {
            boolean retryable = !(failure instanceof OutboxPublishException publishFailure)
                    || publishFailure.retryable();
            String failureCode = failure instanceof OutboxPublishException publishFailure
                    ? publishFailure.failureCode() : "UNEXPECTED_PUBLISH_FAILURE";
            if (failureCode == null || !failureCode.matches("[A-Za-z0-9_.-]{1,128}")) {
                failureCode = "TRANSPORT_FAILURE";
            }
            event.failed(clock.instant(), MAX_ATTEMPTS, retryable, failureCode);
            if (event.getTerminalFailureAt() != null) {
                LOGGER.error("Identity outbox event entered terminal failure: eventId={}, type={}, aggregateVersion={}, attempts={}, errorType={}",
                        event.getEventId(), event.getEventType(), event.getAggregateVersion(),
                        event.getAttemptCount(), failure.getClass().getSimpleName());
            }
        }
        return true;
    }

    @Transactional
    public boolean requeue(UUID eventId) {
        return repository.findForUpdate(eventId)
                .filter(event -> event.getTerminalFailureAt() != null && event.getPublishedAt() == null)
                .map(event -> { event.requeue(clock.instant()); return true; }).orElse(false);
    }
}

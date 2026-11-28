package com.teampulse.identity.domain;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "identity_outbox_events", uniqueConstraints = @UniqueConstraint(
        name = "identity_outbox_aggregate_event_uq",
        columnNames = {"aggregate_type", "aggregate_id", "aggregate_version", "event_type"}))
public class IdentityOutboxEvent {

    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;
    @Column(name = "aggregate_type", nullable = false, length = 64, updatable = false)
    private String aggregateType;
    @Column(name = "aggregate_id", nullable = false, length = 128, updatable = false)
    private String aggregateId;
    @Column(name = "aggregate_version", nullable = false, updatable = false)
    private long aggregateVersion;
    @Column(name = "event_type", nullable = false, length = 128, updatable = false)
    private String eventType;
    @Column(name = "event_version", nullable = false, updatable = false)
    private int eventVersion;
    @Column(name = "correlation_id", nullable = false, updatable = false)
    private UUID correlationId;
    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb", updatable = false)
    private JsonNode payload;
    @Column(name = "published_at")
    private Instant publishedAt;
    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;
    @Column(name = "terminal_failure_at")
    private Instant terminalFailureAt;
    @Column(name = "last_error", length = 512)
    private String lastError;

    protected IdentityOutboxEvent() { }

    public IdentityOutboxEvent(UUID eventId, String aggregateType, String aggregateId, long aggregateVersion,
                               String eventType, UUID correlationId, Instant occurredAt, JsonNode payload) {
        this.eventId = eventId;
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.aggregateVersion = aggregateVersion;
        this.eventType = eventType;
        this.eventVersion = 1;
        this.correlationId = correlationId;
        this.occurredAt = occurredAt;
        this.payload = payload;
        this.nextAttemptAt = occurredAt;
    }

    public UUID getEventId() { return eventId; }
    public String getAggregateType() { return aggregateType; }
    public String getAggregateId() { return aggregateId; }
    public long getAggregateVersion() { return aggregateVersion; }
    public String getEventType() { return eventType; }
    public UUID getCorrelationId() { return correlationId; }
    public Instant getOccurredAt() { return occurredAt; }
    public JsonNode getPayload() { return payload; }
    public Instant getPublishedAt() { return publishedAt; }
    public int getAttemptCount() { return attemptCount; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public Instant getTerminalFailureAt() { return terminalFailureAt; }
    public String getLastError() { return lastError; }

    public void published(Instant now) {
        attemptCount++;
        publishedAt = now;
        lastError = null;
        nextAttemptAt = now;
    }

    public void failed(Instant now, int maximum) {
        failed(now, maximum, true, "TRANSPORT_FAILURE");
    }

    public void failed(Instant now, int maximum, boolean retryable, String failureCode) {
        attemptCount++;
        lastError = failureCode;
        if (!retryable || attemptCount >= maximum) terminalFailureAt = now;
        else nextAttemptAt = now.plusSeconds(Math.min(300L, 1L << Math.min(attemptCount - 1, 8)));
    }

    public void requeue(Instant now) {
        terminalFailureAt = null;
        attemptCount = 0;
        lastError = null;
        nextAttemptAt = now;
    }
}

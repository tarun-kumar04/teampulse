package com.teampulse.challenge.domain;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "challenge_outbox_events")
public class OutboxEventEntity {
    @Id @Column(name = "event_id")
    private UUID eventId;
    @Column(name = "aggregate_type", nullable = false, length = 64)
    private String aggregateType;
    @Column(name = "aggregate_key", nullable = false, length = 128)
    private String aggregateKey;
    @Column(name = "aggregate_version", nullable = false)
    private long aggregateVersion;
    @Column(name = "event_type", nullable = false, length = 128)
    private String eventType;
    @Column(name = "event_version", nullable = false)
    private int eventVersion;
    @Column(name = "correlation_id", nullable = false)
    private UUID correlationId;
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private JsonNode payload;
    @Column(name = "published_at")
    private Instant publishedAt;
    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;
    @Column(name = "terminal_failure_at")
    private Instant terminalFailureAt;
    @Column(name = "last_error", length = 128)
    private String lastError;

    protected OutboxEventEntity() { }
    public OutboxEventEntity(UUID eventId, String aggregateType, String aggregateKey, long aggregateVersion,
                             String eventType, UUID correlationId, Instant occurredAt, JsonNode payload) {
        this.eventId = eventId; this.aggregateType = aggregateType; this.aggregateKey = aggregateKey;
        this.aggregateVersion = aggregateVersion; this.eventType = eventType; this.eventVersion = 1;
        this.correlationId = correlationId; this.occurredAt = occurredAt; this.payload = payload;
        this.nextAttemptAt = occurredAt;
    }
    public UUID getEventId() { return eventId; }
    public String getAggregateType() { return aggregateType; }
    public String getAggregateKey() { return aggregateKey; }
    public long getAggregateVersion() { return aggregateVersion; }
    public String getEventType() { return eventType; }
    public int getEventVersion() { return eventVersion; }
    public UUID getCorrelationId() { return correlationId; }
    public Instant getOccurredAt() { return occurredAt; }
    public JsonNode getPayload() { return payload; }
    public Instant getPublishedAt() { return publishedAt; }
    public int getAttemptCount() { return attemptCount; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public Instant getTerminalFailureAt() { return terminalFailureAt; }
    public String getLastError() { return lastError; }

    public void markPublished(Instant publishedAt) {
        this.publishedAt = publishedAt;
        this.attemptCount++;
        this.lastError = null;
    }

    public void recordFailure(Instant nextAttemptAt, Instant terminalFailureAt, String errorCode) {
        this.attemptCount++;
        this.nextAttemptAt = nextAttemptAt;
        this.terminalFailureAt = terminalFailureAt;
        this.lastError = errorCode;
    }

    public void requeue(Instant retryAt) {
        this.attemptCount = 0;
        this.nextAttemptAt = retryAt;
        this.terminalFailureAt = null;
        this.lastError = null;
    }
}

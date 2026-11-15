package com.teampulse.challenge.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "processed_activity_events")
public class ProcessedActivityEventEntity {
    @Id @Column(name = "event_id")
    private UUID eventId;
    @Column(name = "completion_id", nullable = false, unique = true)
    private UUID completionId;
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    protected ProcessedActivityEventEntity() { }
    public ProcessedActivityEventEntity(UUID eventId, UUID completionId, Instant processedAt) {
        this.eventId = eventId; this.completionId = completionId; this.processedAt = processedAt;
    }
}

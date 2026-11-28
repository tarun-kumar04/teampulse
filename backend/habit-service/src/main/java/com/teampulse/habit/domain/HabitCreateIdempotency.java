package com.teampulse.habit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "habit_create_idempotency")
public class HabitCreateIdempotency {

    @EmbeddedId
    private HabitCreateIdempotencyId id;

    @Column(name = "habit_id", nullable = false)
    private UUID habitId;

    @Column(name = "request_fingerprint", nullable = false, length = 64)
    private String requestFingerprint;

    @Column(name = "response_json", nullable = false, columnDefinition = "text")
    private String responseJson;

    @Column(name = "location", nullable = false, length = 200)
    private String location;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected HabitCreateIdempotency() {
    }

    public HabitCreateIdempotency(HabitCreateIdempotencyId id, UUID habitId,
                                  String requestFingerprint, String responseJson,
                                  String location, Instant createdAt, Instant expiresAt) {
        this.id = id;
        this.habitId = habitId;
        this.requestFingerprint = requestFingerprint;
        this.responseJson = responseJson;
        this.location = location;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public HabitCreateIdempotencyId getId() {
        return id;
    }

    public UUID getHabitId() {
        return habitId;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public String getResponseJson() {
        return responseJson;
    }

    public String getLocation() {
        return location;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}

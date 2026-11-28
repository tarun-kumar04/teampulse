package com.teampulse.habit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "habits")
public class Habit {

    @Id
    @Column(name = "habit_id", nullable = false, updatable = false)
    private UUID habitId;

    @Column(name = "owner_employee_id", nullable = false, updatable = false)
    private UUID ownerEmployeeId;

    @Column(name = "title", nullable = false, length = 120)
    private String title;

    @Column(name = "activity_type", nullable = false, length = 64)
    private String activityType;

    @Column(name = "cadence", nullable = false, length = 32)
    private String cadence;

    @Column(name = "aggregate_version", nullable = false)
    private long aggregateVersion;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Habit() {
    }

    public Habit(UUID habitId, UUID ownerEmployeeId, String title, String activityType,
                 String cadence, Instant now) {
        this.habitId = habitId;
        this.ownerEmployeeId = ownerEmployeeId;
        this.title = title;
        this.activityType = activityType;
        this.cadence = cadence;
        this.aggregateVersion = 1;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String title, String activityType, String cadence, Instant now) {
        if (title != null) {
            this.title = title;
        }
        if (activityType != null) {
            this.activityType = activityType;
        }
        if (cadence != null) {
            this.cadence = cadence;
        }
        this.updatedAt = now;
    }

    public UUID getHabitId() {
        return habitId;
    }

    public UUID getOwnerEmployeeId() {
        return ownerEmployeeId;
    }

    public String getTitle() {
        return title;
    }

    public String getActivityType() {
        return activityType;
    }

    public String getCadence() {
        return cadence;
    }

    public long incrementAggregateVersion() {
        return ++aggregateVersion;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public long getAggregateVersion() {
        return aggregateVersion;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}

package com.teampulse.habit.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "habit_shares")
public class HabitShare {

    @Id
    @Column(name = "share_id", nullable = false, updatable = false)
    private UUID shareId;

    @Generated(event = EventType.INSERT)
    @Column(name = "share_sequence", nullable = false, insertable = false, updatable = false, unique = true)
    private long shareSequence;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "habit_id", nullable = false, updatable = false)
    private Habit habit;

    @Column(name = "team_id", nullable = false, updatable = false)
    private UUID teamId;

    @Column(name = "owner_membership_version", nullable = false, updatable = false)
    private long ownerMembershipVersion;

    @Column(name = "owner_lifecycle_generation", updatable = false)
    private Long ownerLifecycleGeneration;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "habit_share_fields", joinColumns = @JoinColumn(name = "share_id"))
    @Column(name = "field_name", nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private Set<SharedHabitField> sharedFields = new LinkedHashSet<>();

    @Column(name = "granted_at", nullable = false, updatable = false)
    private Instant grantedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoked_by_employee_id")
    private UUID revokedByEmployeeId;

    protected HabitShare() {
    }

    public HabitShare(UUID shareId, Habit habit, UUID teamId, long ownerMembershipVersion,
                      long ownerLifecycleGeneration,
                      Set<SharedHabitField> sharedFields, Instant now) {
        if (ownerLifecycleGeneration <= 0) {
            throw new IllegalArgumentException("ownerLifecycleGeneration must be positive.");
        }
        this.shareId = shareId;
        this.habit = habit;
        this.teamId = teamId;
        this.ownerMembershipVersion = ownerMembershipVersion;
        this.ownerLifecycleGeneration = ownerLifecycleGeneration;
        this.sharedFields = new LinkedHashSet<>(sharedFields);
        this.grantedAt = now;
        this.updatedAt = now;
    }

    public void replaceFields(Set<SharedHabitField> fields, Instant now) {
        sharedFields.clear();
        sharedFields.addAll(fields);
        updatedAt = now;
    }

    public void revoke(UUID employeeId, Instant now) {
        revokedByEmployeeId = employeeId;
        revokedAt = now;
        updatedAt = now;
    }

    public UUID getShareId() { return shareId; }
    public long getShareSequence() { return shareSequence; }
    public Habit getHabit() { return habit; }
    public UUID getTeamId() { return teamId; }
    public long getOwnerMembershipVersion() { return ownerMembershipVersion; }
    public Long getOwnerLifecycleGeneration() { return ownerLifecycleGeneration; }
    public Set<SharedHabitField> getSharedFields() { return Set.copyOf(sharedFields); }
    public Instant getGrantedAt() { return grantedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getRevokedAt() { return revokedAt; }
}
package com.teampulse.challenge.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "challenges")
public class ChallengeEntity {
    @Id @Column(name = "challenge_id")
    private UUID id;
    @Column(name = "team_id", nullable = false)
    private UUID teamId;
    @Column(name = "creator_employee_id", nullable = false)
    private UUID creatorEmployeeId;
    @Column(nullable = false, length = 120)
    private String name;
    @Column(name = "start_at", nullable = false)
    private Instant startAt;
    @Column(name = "end_at", nullable = false)
    private Instant endAt;
    @Column(name = "points_per_activity", nullable = false)
    private int pointsPerActivity;
    @Column(name = "aggregate_version", nullable = false)
    private long aggregateVersion = 1;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ChallengeStatus status = ChallengeStatus.ACTIVE;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "challenge_activity_types", joinColumns = @JoinColumn(name = "challenge_id"))
    @Column(name = "activity_type", nullable = false, length = 64)
    private List<String> eligibleActivityTypes = new ArrayList<>();

    protected ChallengeEntity() { }

    public ChallengeEntity(UUID id, UUID teamId, UUID creatorEmployeeId, String name, Instant startAt, Instant endAt,
                           int pointsPerActivity, Instant createdAt, List<String> activityTypes) {
        this.id = id;
        this.teamId = teamId;
        this.creatorEmployeeId = creatorEmployeeId;
        this.name = name;
        this.startAt = startAt;
        this.endAt = endAt;
        this.pointsPerActivity = pointsPerActivity;
        this.createdAt = createdAt;
        this.eligibleActivityTypes = new ArrayList<>(activityTypes);
    }

    public UUID getId() { return id; }
    public UUID getTeamId() { return teamId; }
    public UUID getCreatorEmployeeId() { return creatorEmployeeId; }
    public String getName() { return name; }
    public Instant getStartAt() { return startAt; }
    public Instant getEndAt() { return endAt; }
    public int getPointsPerActivity() { return pointsPerActivity; }
    public long getAggregateVersion() { return aggregateVersion; }
    public Instant getCreatedAt() { return createdAt; }
    public List<String> getEligibleActivityTypes() { return List.copyOf(eligibleActivityTypes); }
    public long nextAggregateVersion() { return ++aggregateVersion; }
    public boolean accepts(String activityType, Instant completionTime) {
        return status == ChallengeStatus.ACTIVE
                && eligibleActivityTypes.contains(activityType)
                && !completionTime.isBefore(startAt)
                && !completionTime.isAfter(endAt);
    }
    public ChallengeStatus getStatus() {
        return status;
    }
    public void archive() {
        if (this.status == ChallengeStatus.ARCHIVED) {
            return;
        }

        this.status = ChallengeStatus.ARCHIVED;
        nextAggregateVersion();
    }

    public void updateDetails(
            String name,
            Instant startAt,
            Instant endAt,
            int pointsPerActivity,
            List<String> activityTypes) {

        this.name = name;
        this.startAt = startAt;
        this.endAt = endAt;
        this.pointsPerActivity = pointsPerActivity;
        this.eligibleActivityTypes = new ArrayList<>(activityTypes);
        nextAggregateVersion();
    }

    public void rename(String name) {
        this.name = name;
        nextAggregateVersion();
    }
}

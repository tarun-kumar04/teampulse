package com.teampulse.challenge.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "challenge_participations")
public class ParticipationEntity {
    @Id @Column(name = "participation_id")
    private UUID id;
    @Column(name = "challenge_id", nullable = false)
    private UUID challengeId;
    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;
    @Column(nullable = false, length = 16)
    private String status;
    @Column(name = "leaderboard_opt_in", nullable = false)
    private boolean leaderboardOptIn;
    @Column(name = "progress_value", nullable = false)
    private long progressValue;
    @Column(name = "progress_version", nullable = false)
    private long progressVersion;
    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;
    @Column(name = "left_at")
    private Instant leftAt;

    protected ParticipationEntity() { }
    public ParticipationEntity(UUID id, UUID challengeId, UUID employeeId, boolean leaderboardOptIn, Instant joinedAt) {
        this.id = id; this.challengeId = challengeId; this.employeeId = employeeId;
        this.status = "ACTIVE"; this.leaderboardOptIn = leaderboardOptIn; this.joinedAt = joinedAt;
    }
    public UUID getId() { return id; }
    public UUID getChallengeId() { return challengeId; }
    public UUID getEmployeeId() { return employeeId; }
    public String getStatus() { return status; }
    public boolean isActive() { return "ACTIVE".equals(status); }
    public boolean isLeaderboardOptIn() { return leaderboardOptIn; }
    public long getProgressValue() { return progressValue; }
    public long getProgressVersion() { return progressVersion; }
    public Instant getJoinedAt() { return joinedAt; }
    public Instant getLeftAt() { return leftAt; }
    public void rejoin(boolean optIn, Instant at) {
        status = "ACTIVE"; leaderboardOptIn = optIn; joinedAt = at; leftAt = null;
    }
    public void setLeaderboardOptIn(boolean value) { leaderboardOptIn = value; }
    public void leave(Instant at) { status = "LEFT"; leftAt = at; }
    public long addProgress(long points) { progressValue = Math.addExact(progressValue, points); return ++progressVersion; }
}

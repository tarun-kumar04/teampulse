package com.teampulse.challenge.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "challenge_badge_awards")
public class BadgeAwardEntity {
    @Id @Column(name = "badge_award_id")
    private UUID id;
    @Column(name = "challenge_id", nullable = false)
    private UUID challengeId;
    @Column(name = "participation_id", nullable = false)
    private UUID participationId;
    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;
    @Column(name = "badge_code", nullable = false, length = 64)
    private String badgeCode;
    @Column(name = "awarded_at", nullable = false)
    private Instant awardedAt;

    protected BadgeAwardEntity() { }
    public BadgeAwardEntity(UUID id, UUID challengeId, UUID participationId, UUID employeeId, String badgeCode, Instant awardedAt) {
        this.id = id; this.challengeId = challengeId; this.participationId = participationId;
        this.employeeId = employeeId; this.badgeCode = badgeCode; this.awardedAt = awardedAt;
    }
    public UUID getId() { return id; }
    public UUID getChallengeId() { return challengeId; }
    public UUID getParticipationId() { return participationId; }
    public UUID getEmployeeId() { return employeeId; }
    public String getBadgeCode() { return badgeCode; }
    public Instant getAwardedAt() { return awardedAt; }
}

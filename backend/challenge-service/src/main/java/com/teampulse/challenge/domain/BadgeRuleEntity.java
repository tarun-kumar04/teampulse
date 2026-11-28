package com.teampulse.challenge.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "challenge_badge_rules")
public class BadgeRuleEntity {
    @Id @Column(name = "badge_rule_id")
    private UUID id;
    @Column(name = "challenge_id", nullable = false)
    private UUID challengeId;
    @Column(name = "badge_code", nullable = false, length = 64)
    private String badgeCode;
    @Column(name = "minimum_progress", nullable = false)
    private long minimumProgress;

    protected BadgeRuleEntity() { }
    public BadgeRuleEntity(UUID id, UUID challengeId, String badgeCode, long minimumProgress) {
        this.id = id; this.challengeId = challengeId; this.badgeCode = badgeCode; this.minimumProgress = minimumProgress;
    }
    public UUID getId() { return id; }
    public UUID getChallengeId() { return challengeId; }
    public String getBadgeCode() { return badgeCode; }
    public long getMinimumProgress() { return minimumProgress; }
}

package com.teampulse.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "team_memberships")
public class TeamMembership {

    @EmbeddedId
    private TeamMembershipId id;

    @Column(name = "membership_version", nullable = false)
    private long membershipVersion;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    protected TeamMembership() { }

    public TeamMembership(TeamMembershipId id, long membershipVersion, boolean active, Instant changedAt) {
        this.id = id;
        this.membershipVersion = membershipVersion;
        this.active = active;
        this.changedAt = changedAt;
    }

    public boolean transition(boolean active, Instant now) {
        if (this.active == active) return false;
        this.active = active;
        membershipVersion++;
        changedAt = now;
        return true;
    }

    public TeamMembershipId getId() { return id; }
    public long getMembershipVersion() { return membershipVersion; }
    public boolean isActive() { return active; }
}

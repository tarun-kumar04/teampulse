package com.teampulse.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class TeamMembershipId implements Serializable {

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "team_id", nullable = false)
    private UUID teamId;

    protected TeamMembershipId() { }

    public TeamMembershipId(UUID employeeId, UUID teamId) {
        this.employeeId = employeeId;
        this.teamId = teamId;
    }

    public UUID getEmployeeId() { return employeeId; }
    public UUID getTeamId() { return teamId; }

    @Override public boolean equals(Object other) {
        return this == other || other instanceof TeamMembershipId that
                && Objects.equals(employeeId, that.employeeId) && Objects.equals(teamId, that.teamId);
    }

    @Override public int hashCode() { return Objects.hash(employeeId, teamId); }
}

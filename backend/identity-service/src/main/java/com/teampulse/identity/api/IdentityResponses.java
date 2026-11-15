package com.teampulse.identity.api;

import com.teampulse.identity.domain.Employee;
import com.teampulse.identity.domain.EmployeeRole;
import com.teampulse.identity.domain.Team;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class IdentityResponses {
    private IdentityResponses() { }

    public record EmployeeView(UUID employeeId, Set<EmployeeRole> roles, List<UUID> teamIds, String status) { }
    public record TeamView(UUID teamId, String displayName) { }
    public record EmployeeAdminView(UUID employeeId, String issuerSubject, Set<EmployeeRole> roles,
                                    String status, long lifecycleGeneration) { }
    public record TeamAdminView(UUID teamId, String displayName, Instant createdAt) { }
    public record MembershipView(UUID employeeId, UUID teamId, long membershipVersion, boolean active) { }

    public static EmployeeAdminView admin(Employee employee) {
        return new EmployeeAdminView(employee.getEmployeeId(), employee.getIssuerSubject(), employee.getRoles(),
                employee.isActive() ? "ACTIVE" : "INACTIVE", employee.getLifecycleGeneration());
    }

    public static TeamAdminView admin(Team team, Instant createdAt) {
        return new TeamAdminView(team.getTeamId(), team.getDisplayName(), createdAt);
    }
}

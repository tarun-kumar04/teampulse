package com.teampulse.identity;

import com.teampulse.identity.api.TeamMembershipAuthorizationRequest;
import com.teampulse.identity.domain.Employee;
import com.teampulse.identity.domain.EmployeeRole;
import com.teampulse.identity.domain.Team;
import com.teampulse.identity.domain.TeamMembership;
import com.teampulse.identity.domain.TeamMembershipId;
import com.teampulse.identity.repository.EmployeeRepository;
import com.teampulse.identity.repository.TeamMembershipRepository;
import com.teampulse.identity.repository.TeamRepository;
import com.teampulse.identity.service.MembershipAuthorizationService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MembershipAuthorizationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-20T12:00:00Z");

    @Test
    void returnsGenerationOnlyForActiveOwnersWithValidTeamMembership() {
        EmployeeRepository employees = mock(EmployeeRepository.class);
        TeamRepository teams = mock(TeamRepository.class);
        TeamMembershipRepository memberships = mock(TeamMembershipRepository.class);
        MembershipAuthorizationService service = new MembershipAuthorizationService(
                employees, teams, memberships, 100);

        UUID teamId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        UUID reactivatedOwnerId = UUID.randomUUID();
        UUID inactiveOwnerId = UUID.randomUUID();
        UUID nonMemberOwnerId = UUID.randomUUID();
        UUID unknownOwnerId = UUID.randomUUID();
        Team team = new Team(teamId, "Team", NOW);
        Employee viewer = employee(viewerId, "viewer");
        Employee reactivatedOwner = employee(reactivatedOwnerId, "reactivated-owner");
        reactivatedOwner.setActive(false, NOW.plusSeconds(1));
        reactivatedOwner.setActive(true, NOW.plusSeconds(2));
        reactivatedOwner.setActive(false, NOW.plusSeconds(3));
        reactivatedOwner.setActive(true, NOW.plusSeconds(4));
        Employee inactiveOwner = employee(inactiveOwnerId, "inactive-owner");
        inactiveOwner.setActive(false, NOW.plusSeconds(1));
        Employee nonMemberOwner = employee(nonMemberOwnerId, "non-member-owner");

        when(teams.findById(teamId)).thenReturn(Optional.of(team));
        when(employees.findById(viewerId)).thenReturn(Optional.of(viewer));
        when(employees.findById(reactivatedOwnerId)).thenReturn(Optional.of(reactivatedOwner));
        when(employees.findById(inactiveOwnerId)).thenReturn(Optional.of(inactiveOwner));
        when(employees.findById(nonMemberOwnerId)).thenReturn(Optional.of(nonMemberOwner));
        when(employees.findById(unknownOwnerId)).thenReturn(Optional.empty());
        when(memberships.findActive(viewerId, teamId)).thenReturn(Optional.of(membership(viewerId, teamId, 5L)));
        when(memberships.findActive(reactivatedOwnerId, teamId))
                .thenReturn(Optional.of(membership(reactivatedOwnerId, teamId, 7L)));
        when(memberships.findActive(nonMemberOwnerId, teamId)).thenReturn(Optional.empty());

        var response = service.authorize(new TeamMembershipAuthorizationRequest(teamId, viewerId,
                List.of(reactivatedOwnerId, inactiveOwnerId, nonMemberOwnerId, unknownOwnerId)));

        assertThat(response.viewerAuthorized()).isTrue();
        assertThat(response.viewerMembershipVersion()).isEqualTo(5L);
        assertThat(response.ownerMembershipVersions()).containsOnly(java.util.Map.entry(reactivatedOwnerId, 7L));
        assertThat(response.ownerLifecycleGenerations()).containsOnly(java.util.Map.entry(reactivatedOwnerId, 5L));
    }

    private Employee employee(UUID employeeId, String subject) {
        return new Employee(employeeId, subject, true, Set.of(EmployeeRole.EMPLOYEE), NOW);
    }

    private TeamMembership membership(UUID employeeId, UUID teamId, long version) {
        return new TeamMembership(new TeamMembershipId(employeeId, teamId), version, true, NOW);
    }
}

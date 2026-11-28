package com.teampulse.identity.service;

import com.teampulse.identity.api.CreateTeamRequest;
import com.teampulse.identity.api.EmployeePatchRequest;
import com.teampulse.identity.api.EmployeeProvisionRequest;
import com.teampulse.identity.api.IdentityResponses;
import com.teampulse.identity.domain.Employee;
import com.teampulse.identity.domain.EmployeeRole;
import com.teampulse.identity.domain.Team;
import com.teampulse.identity.domain.TeamMembership;
import com.teampulse.identity.domain.TeamMembershipChangedEvent;
import com.teampulse.identity.domain.TeamMembershipId;
import com.teampulse.identity.repository.EmployeeRepository;
import com.teampulse.identity.repository.TeamMembershipRepository;
import com.teampulse.identity.repository.TeamRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class IdentityManagementService {

    private final EmployeeRepository employeeRepository;
    private final TeamRepository teamRepository;
    private final TeamMembershipRepository membershipRepository;
    private final IdentityLifecycleEventWriter eventWriter;
    private final Clock clock;

    public IdentityManagementService(EmployeeRepository employeeRepository,
                                     TeamRepository teamRepository,
                                     TeamMembershipRepository membershipRepository,
                                     IdentityLifecycleEventWriter eventWriter,
                                     Clock clock) {
        this.employeeRepository = employeeRepository;
        this.teamRepository = teamRepository;
        this.membershipRepository = membershipRepository;
        this.eventWriter = eventWriter;
        this.clock = clock;
    }

    @Transactional
    public IdentityResponses.EmployeeAdminView provisionEmployee(EmployeeProvisionRequest request) {
        if (employeeRepository.findByIssuerSubject(request.issuerSubject().trim()).isPresent()) {
            throw new EmployeeSubjectConflictException();
        }
        Instant now = clock.instant();
        Employee employee = employeeRepository.save(new Employee(UUID.randomUUID(), request.issuerSubject().trim(),
                request.active() == null || request.active(), request.roles(), now));
        return IdentityResponses.admin(employee);
    }

    @Transactional
    public IdentityResponses.EmployeeAdminView updateEmployee(UUID employeeId, EmployeePatchRequest request,
                                                              UUID correlationId) {
        Employee employee = employeeRepository.findByIdForUpdate(employeeId)
                .orElseThrow(IdentityNotFoundException::new);
        Instant now = clock.instant();
        boolean deactivated = request.active() != null && employee.isActive() && !request.active();
        if (request.active() != null) {
            employee.setActive(request.active(), now);
        }
        if (request.roles() != null) {
            if (request.roles().isEmpty()) throw new IdentityBadRequestException("roles must not be empty.");
            employee.replaceRoles(request.roles(), now);
        }
        if (deactivated) {
            List<TeamMembership> activeMemberships = membershipRepository
                    .findAllActiveForEmployeeForUpdate(employeeId);
            for (TeamMembership membership : activeMemberships) {
                membership.transition(false, now);
                eventWriter.membershipChanged(membership, TeamMembershipChangedEvent.Change.REMOVED,
                        correlationId, now);
            }
            eventWriter.employeeDeactivated(employee, correlationId, now);
        }
        return IdentityResponses.admin(employee);
    }

    @Transactional(readOnly = true)
    public List<IdentityResponses.TeamAdminView> listActiveTeamsForAdmin() {
        return teamRepository.findAllByActiveTrueOrderByDisplayNameAsc().stream()
                .map(team -> IdentityResponses.admin(team, team.getCreatedAt()))
                .toList();
    }

    @Transactional
    public IdentityResponses.TeamAdminView createTeam(CreateTeamRequest request) {
        Instant now = clock.instant();
        Team team = teamRepository.save(new Team(UUID.randomUUID(), request.displayName().trim(), now));
        return IdentityResponses.admin(team, now);
    }

    @Transactional
    public IdentityResponses.MembershipView setMembership(UUID employeeId, UUID teamId, boolean active,
                                                          UUID correlationId) {
        Employee employee = employeeRepository.findByIdForUpdate(employeeId)
                .orElseThrow(IdentityNotFoundException::new);
        if (!employee.isActive()) throw new IdentityNotFoundException();
        Team team = teamRepository.findByIdForUpdate(teamId).orElseThrow(IdentityNotFoundException::new);
        if (!team.isActive()) throw new IdentityNotFoundException();

        TeamMembershipId id = new TeamMembershipId(employeeId, teamId);
        TeamMembership membership = membershipRepository.findForUpdate(id).orElse(null);
        Instant now = clock.instant();
        boolean changed;
        if (membership == null) {
            if (!active) throw new IdentityNotFoundException();
            membership = new TeamMembership(id, 1, true, now);
            membershipRepository.save(membership);
            changed = true;
        } else {
            changed = membership.transition(active, now);
        }
        if (changed) {
            eventWriter.membershipChanged(membership, active
                            ? TeamMembershipChangedEvent.Change.ADDED : TeamMembershipChangedEvent.Change.REMOVED,
                    correlationId, now);
        }
        return new IdentityResponses.MembershipView(employeeId, teamId,
                membership.getMembershipVersion(), membership.isActive());
    }

    @Transactional(readOnly = true)
    public IdentityResponses.EmployeeView currentEmployee(UUID employeeId) {
        Employee employee = employeeRepository.findById(employeeId).filter(Employee::isActive)
                .orElseThrow(IdentityNotFoundException::new);
        List<UUID> teams = membershipRepository.findAllActiveForEmployee(employeeId).stream()
                .map(TeamMembership::getId).map(TeamMembershipId::getTeamId)
                .filter(id -> teamRepository.findById(id).map(Team::isActive).orElse(false))
                .toList();
        return new IdentityResponses.EmployeeView(employeeId, employee.getRoles(), teams, "ACTIVE");
    }

    @Transactional(readOnly = true)
    public List<IdentityResponses.TeamView> currentTeams(UUID employeeId) {
        currentEmployee(employeeId);
        List<IdentityResponses.TeamView> result = new ArrayList<>();
        for (TeamMembership membership : membershipRepository.findAllActiveForEmployee(employeeId)) {
            teamRepository.findById(membership.getId().getTeamId()).filter(Team::isActive)
                    .ifPresent(team -> result.add(new IdentityResponses.TeamView(team.getTeamId(), team.getDisplayName())));
        }
        return List.copyOf(result);
    }
}

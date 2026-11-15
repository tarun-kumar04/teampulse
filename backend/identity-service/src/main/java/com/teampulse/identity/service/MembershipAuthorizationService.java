package com.teampulse.identity.service;

import com.teampulse.identity.api.TeamMembershipAuthorizationRequest;
import com.teampulse.identity.api.TeamMembershipAuthorizationResponse;
import com.teampulse.identity.domain.Employee;
import com.teampulse.identity.domain.Team;
import com.teampulse.identity.domain.TeamMembership;
import com.teampulse.identity.repository.EmployeeRepository;
import com.teampulse.identity.repository.TeamMembershipRepository;
import com.teampulse.identity.repository.TeamRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class MembershipAuthorizationService {

    private final EmployeeRepository employeeRepository;
    private final TeamRepository teamRepository;
    private final TeamMembershipRepository membershipRepository;
    private final int maximumOwners;

    public MembershipAuthorizationService(EmployeeRepository employeeRepository,
                                          TeamRepository teamRepository,
                                          TeamMembershipRepository membershipRepository,
                                          @Value("${teampulse.identity.max-authorization-owners:100}") int maximumOwners) {
        this.employeeRepository = employeeRepository;
        this.teamRepository = teamRepository;
        this.membershipRepository = membershipRepository;
        this.maximumOwners = maximumOwners;
    }

    @Transactional(readOnly = true)
    public TeamMembershipAuthorizationResponse authorize(TeamMembershipAuthorizationRequest request) {
        if (request.ownerEmployeeIds() == null) {
            throw new IdentityBadRequestException("ownerEmployeeIds is required.");
        }
        Set<UUID> owners = new HashSet<>(request.ownerEmployeeIds());
        if (owners.size() > maximumOwners) {
            throw new IdentityBadRequestException("At most 100 unique ownerEmployeeIds are allowed.");
        }
        if (request.ownerEmployeeIds().stream().anyMatch(id -> id == null)) {
            throw new IdentityBadRequestException("ownerEmployeeIds must not contain null.");
        }
        Team team = teamRepository.findById(request.teamId()).orElse(null);
        Employee viewer = employeeRepository.findById(request.viewerEmployeeId()).orElse(null);
        if (team == null || !team.isActive() || viewer == null || !viewer.isActive()) {
            return new TeamMembershipAuthorizationResponse(false, null, Map.of(), Map.of());
        }
        TeamMembership viewerMembership = membershipRepository.findActive(viewer.getEmployeeId(), team.getTeamId())
                .orElse(null);
        if (viewerMembership == null) {
            return new TeamMembershipAuthorizationResponse(false, null, Map.of(), Map.of());
        }
        Map<UUID, Long> versions = new HashMap<>();
        Map<UUID, Long> lifecycleGenerations = new HashMap<>();
        for (UUID ownerId : owners) {
            Employee owner = employeeRepository.findById(ownerId).orElse(null);
            if (owner == null || !owner.isActive()) continue;
            membershipRepository.findActive(ownerId, team.getTeamId()).ifPresent(membership -> {
                versions.put(ownerId, membership.getMembershipVersion());
                lifecycleGenerations.put(ownerId, owner.getLifecycleGeneration());
            });
        }
        return new TeamMembershipAuthorizationResponse(true, viewerMembership.getMembershipVersion(), versions,
                lifecycleGenerations);
    }
}

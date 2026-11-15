package com.teampulse.identity.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.identity.domain.Employee;
import com.teampulse.identity.domain.IdentityOutboxEvent;
import com.teampulse.identity.domain.TeamMembership;
import com.teampulse.identity.domain.TeamMembershipChangedEvent;
import com.teampulse.identity.repository.IdentityOutboxRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class IdentityLifecycleEventWriter {
    private final IdentityOutboxRepository repository;
    private final ObjectMapper objectMapper;

    public IdentityLifecycleEventWriter(IdentityOutboxRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    public TeamMembershipChangedEvent membershipChanged(TeamMembership membership,
                                                        TeamMembershipChangedEvent.Change change,
                                                        UUID correlationId, Instant occurredAt) {
        UUID eventId = UUID.randomUUID();
        UUID employeeId = membership.getId().getEmployeeId();
        UUID teamId = membership.getId().getTeamId();
        String aggregateId = employeeId + ":" + teamId;
        long version = membership.getMembershipVersion();
        Map<String, Object> payload = envelope(eventId, correlationId, occurredAt, aggregateId, version);
        payload.put("employeeId", employeeId);
        payload.put("teamId", teamId);
        payload.put("change", change.name());
        payload.put("membershipVersion", version);
        persist(eventId, "TEAM_MEMBERSHIP", aggregateId, version, "TeamMembershipChanged.v1",
                correlationId, occurredAt, payload);
        return new TeamMembershipChangedEvent(eventId, 1, correlationId, occurredAt, aggregateId, version,
                employeeId, teamId, change, version);
    }

    public void employeeDeactivated(Employee employee, UUID correlationId, Instant now) {
        UUID eventId = UUID.randomUUID();
        long generation = employee.getLifecycleGeneration();
        String aggregateId = employee.getEmployeeId().toString();
        Map<String, Object> payload = envelope(eventId, correlationId, now, aggregateId, generation);
        payload.put("employeeId", employee.getEmployeeId());
        payload.put("deactivatedAt", now.toString());
        // Kept as a compatibility alias for the original contract; new consumers must use lifecycleGeneration.
        payload.put("membershipVersion", generation);
        payload.put("lifecycleGeneration", generation);
        persist(eventId, "EMPLOYEE", aggregateId, generation, "EmployeeDeactivated.v1",
                correlationId, now, payload);
    }

    private Map<String, Object> envelope(UUID eventId, UUID correlationId, Instant occurredAt,
                                         String aggregateId, long aggregateVersion) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId);
        payload.put("eventVersion", 1);
        payload.put("correlationId", correlationId);
        payload.put("occurredAt", occurredAt.toString());
        payload.put("aggregateId", aggregateId);
        payload.put("aggregateVersion", aggregateVersion);
        return payload;
    }

    private void persist(UUID eventId, String aggregateType, String aggregateId, long version,
                         String eventType, UUID correlationId, Instant occurredAt, Map<String, Object> payload) {
        JsonNode json = objectMapper.valueToTree(payload);
        repository.save(new IdentityOutboxEvent(eventId, aggregateType, aggregateId, version,
                eventType, correlationId, occurredAt, json));
    }
}

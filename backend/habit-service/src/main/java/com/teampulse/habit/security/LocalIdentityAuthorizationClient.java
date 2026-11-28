package com.teampulse.habit.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Component
@Profile("(local | test) & !prod & !production & !staging")
public class LocalIdentityAuthorizationClient implements IdentityAuthorizationClient {

    private static final String DEMO_MEMBERSHIPS = String.join(",",
            "10000000-0000-4000-8000-000000000001:20000000-0000-4000-8000-000000000001:1",
            "10000000-0000-4000-8000-000000000002:20000000-0000-4000-8000-000000000001:1",
            "10000000-0000-4000-8000-000000000003:20000000-0000-4000-8000-000000000001:1",
            "10000000-0000-4000-8000-000000000004:20000000-0000-4000-8000-000000000001:1",
            "10000000-0000-4000-8000-000000000005:20000000-0000-4000-8000-000000000001:1",
            "10000000-0000-4000-8000-000000000006:20000000-0000-4000-8000-000000000001:1");

    private final Map<MembershipKey, Long> memberships;

    public LocalIdentityAuthorizationClient(
            @Value("${teampulse.identity.local-memberships:}") String configuredMemberships) {
        this.memberships = parseMemberships(
            configuredMemberships == null || configuredMemberships.isBlank()
                ? DEMO_MEMBERSHIPS : configuredMemberships);
    }

    @Override
    public IdentityAuthorizationResult authorize(UUID teamId, UUID viewerEmployeeId,
                                                 Collection<UUID> ownerEmployeeIds) {
        Long viewerVersion = memberships.get(new MembershipKey(viewerEmployeeId, teamId));
        if (viewerVersion == null) {
            return new IdentityAuthorizationResult(false, null, Map.of());
        }
        Map<UUID, Long> ownerVersions = new HashMap<>();
        ownerEmployeeIds.stream().distinct().forEach(ownerId -> {
            Long version = memberships.get(new MembershipKey(ownerId, teamId));
            if (version != null) {
                ownerVersions.put(ownerId, version);
            }
        });
        Map<UUID, Long> ownerGenerations = new HashMap<>();
        ownerVersions.keySet().forEach(ownerId -> ownerGenerations.put(ownerId, 1L));
        return new IdentityAuthorizationResult(true, viewerVersion, ownerVersions, ownerGenerations);
    }

    private Map<MembershipKey, Long> parseMemberships(String configured) {
        Map<MembershipKey, Long> result = new HashMap<>();
        if (configured == null || configured.isBlank()) {
            return Map.of();
        }
        for (String item : configured.split(",")) {
            String[] parts = item.trim().split(":");
            if (parts.length != 3) {
                throw new IllegalStateException("TEAM_PULSE_LOCAL_MEMBERSHIPS entries must be employee:team:version.");
            }
            try {
                MembershipKey key = new MembershipKey(UUID.fromString(parts[0]), UUID.fromString(parts[1]));
                long version = Long.parseLong(parts[2]);
                if (version < 0 || result.putIfAbsent(key, version) != null) {
                    throw new IllegalStateException("Local team memberships must be unique and have non-negative versions.");
                }
            } catch (IllegalArgumentException exception) {
                throw new IllegalStateException("TEAM_PULSE_LOCAL_MEMBERSHIPS contains an invalid entry.", exception);
            }
        }
        return Map.copyOf(result);
    }

    private record MembershipKey(UUID employeeId, UUID teamId) { }
}
package com.teampulse.identity.api;

import java.util.Map;
import java.util.UUID;

public record TeamMembershipAuthorizationResponse(boolean viewerAuthorized,
                                                  Long viewerMembershipVersion,
                                                  Map<UUID, Long> ownerMembershipVersions,
                                                  Map<UUID, Long> ownerLifecycleGenerations) {

    public TeamMembershipAuthorizationResponse(boolean viewerAuthorized, Long viewerMembershipVersion,
                                               Map<UUID, Long> ownerMembershipVersions) {
        this(viewerAuthorized, viewerMembershipVersion, ownerMembershipVersions, Map.of());
    }

    public TeamMembershipAuthorizationResponse {
        ownerMembershipVersions = ownerMembershipVersions == null ? Map.of() : Map.copyOf(ownerMembershipVersions);
        ownerLifecycleGenerations = ownerLifecycleGenerations == null
                ? Map.of() : Map.copyOf(ownerLifecycleGenerations);
        if (!viewerAuthorized && !ownerMembershipVersions.isEmpty()) {
            throw new IllegalArgumentException("Denied viewers cannot receive owner membership versions.");
        }
        if (!viewerAuthorized && !ownerLifecycleGenerations.isEmpty()) {
            throw new IllegalArgumentException("Denied viewers cannot receive owner lifecycle generations.");
        }
        if (ownerLifecycleGenerations.values().stream().anyMatch(generation -> generation == null || generation <= 0)) {
            throw new IllegalArgumentException("Owner lifecycle generations must be positive.");
        }
    }
}

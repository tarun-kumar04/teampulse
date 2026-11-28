package com.teampulse.habit.security;

import java.util.Map;
import java.util.UUID;

public record IdentityAuthorizationResult(
        boolean viewerAuthorized,
        Long viewerMembershipVersion,
        Map<UUID, Long> ownerMembershipVersions,
        Map<UUID, Long> ownerLifecycleGenerations) {

    public IdentityAuthorizationResult(boolean viewerAuthorized, Long viewerMembershipVersion,
                                       Map<UUID, Long> ownerMembershipVersions) {
        this(viewerAuthorized, viewerMembershipVersion, ownerMembershipVersions, Map.of());
    }

    public IdentityAuthorizationResult {
        ownerMembershipVersions = ownerMembershipVersions == null ? Map.of() : Map.copyOf(ownerMembershipVersions);
        ownerLifecycleGenerations = ownerLifecycleGenerations == null
                ? Map.of() : Map.copyOf(ownerLifecycleGenerations);
        if (!viewerAuthorized && !ownerMembershipVersions.isEmpty()) {
            throw new IllegalArgumentException("Denied viewer responses cannot contain owner membership data.");
        }
        if (!viewerAuthorized && !ownerLifecycleGenerations.isEmpty()) {
            throw new IllegalArgumentException("Denied viewer responses cannot contain owner lifecycle data.");
        }
    }
}
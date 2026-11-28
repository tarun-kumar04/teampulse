package com.teampulse.identity.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record TeamMembershipAuthorizationRequest(
        @NotNull UUID teamId,
        @NotNull UUID viewerEmployeeId,
        @NotNull @Size(max = 100) List<@NotNull UUID> ownerEmployeeIds) {
}

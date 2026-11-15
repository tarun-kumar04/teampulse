package com.teampulse.challenge.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;

public record UpdateChallengeRequest(
        @NotBlank @Size(max = 120) String name,
        Instant startAt,
        @Future Instant endAt,
        Set<@NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]{1,63}") String> eligibleActivityTypes,
        @Min(1) @Max(1000) Integer pointsPerActivity,
        @Size(max = 20) List<CreateChallengeRequest.@Valid BadgeRuleRequest> badgeRules
) {
    public boolean hasConfigurationChanges() {
        return startAt != null || endAt != null || eligibleActivityTypes != null
                || pointsPerActivity != null || badgeRules != null;
    }

    public boolean hasCompleteConfiguration() {
        return startAt != null && endAt != null && eligibleActivityTypes != null
                && !eligibleActivityTypes.isEmpty() && pointsPerActivity != null;
    }
}
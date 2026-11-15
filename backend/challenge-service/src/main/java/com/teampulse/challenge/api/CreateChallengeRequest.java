package com.teampulse.challenge.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public record CreateChallengeRequest(
        @NotNull UUID teamId,
        @NotBlank @Size(max = 120) String name,
        @NotNull Instant startAt,
        @NotNull @Future Instant endAt,
        @NotEmpty Set<@NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]{1,63}") String> eligibleActivityTypes,
        @NotNull @Valid ScoringRule scoringRule,
        @Size(max = 20) List<@Valid BadgeRuleRequest> badgeRules) {
    public record ScoringRule(@Min(1) @jakarta.validation.constraints.Max(1000) int pointsPerActivity) { }
    public record BadgeRuleRequest(
            @NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]{1,63}") String badgeCode,
            @Min(1) long minimumProgress) { }
}

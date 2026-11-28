package com.teampulse.challenge.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.teampulse.challenge.domain.ChallengeStatus;

public final class ChallengeResponses {
    private ChallengeResponses() { }
    public record BadgeRuleResponse(String badgeCode, long minimumProgress) { }
    public record ChallengeResponse(
            UUID challengeId,
            UUID teamId,
            String name,
            Instant startAt,
            Instant endAt,
            List<String> eligibleActivityTypes,
            int pointsPerActivity,
            List<BadgeRuleResponse> badgeRules,
            Instant createdAt,
            ChallengeStatus status
    ) { }
    public record ParticipationResponse(UUID participationId, UUID challengeId, String status, long progressValue,
                                        String progressUnit, boolean leaderboardOptIn, Instant joinedAt,
                                        Instant leftAt, List<String> badges) { }
    public record TeamProgressResponse(UUID challengeId, boolean suppressed, Long averageProgress,
                                       String progressUnit) { }
    public record LeaderboardEntry(int rank, UUID employeeId, long progressValue, String progressUnit) { }
    public record BadgeResponse(UUID badgeAwardId, UUID challengeId, String badgeCode, Instant awardedAt) { }
}

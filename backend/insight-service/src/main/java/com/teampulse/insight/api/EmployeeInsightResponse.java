package com.teampulse.insight.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record EmployeeInsightResponse(Instant from, Instant to, String activityType,
                                      List<DailyActivity> activityTrend, ActivityPage activities,
                                      List<StreakInsight> streaks, List<ChallengeInsight> challenges,
                                      List<BadgeInsight> badges) {
    public record DailyActivity(LocalDate date, long completions) { }
    public record ActivityInsight(String activityType, Instant completedAt) { }
    public record ActivityPage(List<ActivityInsight> items, int limit, int offset, boolean hasMore) { }
    public record StreakInsight(String streakId, long currentCount, long bestCount, Instant updatedAt) { }
    public record ChallengeInsight(String challengeId, String teamId, double progressValue,
                                   String progressUnit, Instant updatedAt) { }
    public record BadgeInsight(String badgeAwardId, String challengeId, String badgeCode, Instant awardedAt) { }
}

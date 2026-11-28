package com.teampulse.insight.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.teampulse.insight.projection.InsightProjectionStore;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class InsightReadService {
    public static final int MIN_COHORT = 5; // Proposed project policy assumption; not externally approved.
    private static final Set<String> ACTIVITY_TYPES = Set.of("WALKING", "RUNNING", "CYCLING", "SWIMMING",
            "YOGA", "MEDITATION", "WORKOUT", "OTHER");
    private final InsightProjectionStore store;

    public InsightReadService(InsightProjectionStore store) { this.store = store; }

    public EmployeeInsightResponse employee(UUID employeeId, Instant from, Instant to,
                                            String activityType, int limit, int offset) {
        List<JsonNode> all = store.findByPartition("EMPLOYEE#" + employeeId, "");
        List<JsonNode> activities = all.stream().filter(n -> "ACTIVITY".equals(n.path("kind").asText()))
                .filter(n -> within(instant(n, "completionTime"), from, to))
                .filter(n -> activityType == null || activityType.equals(n.path("activityType").asText()))
                .sorted(Comparator.comparing((JsonNode n) -> instant(n, "completionTime")).reversed()
                        .thenComparing(n -> n.path("completionId").asText()))
                .toList();
        Map<LocalDate, Long> counts = new TreeMap<>();
        activities.forEach(n -> counts.merge(instant(n, "completionTime").atZone(ZoneOffset.UTC).toLocalDate(), 1L, Long::sum));
        int start = Math.min(offset, activities.size());
        int end = Math.min(start + limit, activities.size());
        List<InsightReadService.ActivityRow> page = activities.subList(start, end).stream()
                .map(n -> new ActivityRow(n.path("activityType").asText(), instant(n, "completionTime"))).toList();

        List<EmployeeInsightResponse.StreakInsight> streaks = all.stream()
                .filter(n -> "STREAK".equals(n.path("kind").asText()))
                .map(n -> new EmployeeInsightResponse.StreakInsight(n.path("streakId").asText(), n.path("currentCount").asLong(),
                        n.path("bestCount").asLong(), instant(n, "updatedAt"))).toList();
        Map<String, JsonNode> challenges = new LinkedHashMap<>();
        all.stream().filter(n -> "CHALLENGE".equals(n.path("kind").asText()))
                .forEach(n -> challenges.put(n.path("challengeId").asText(), n));
        all.stream().filter(n -> "CHALLENGE_PROGRESS".equals(n.path("kind").asText())).forEach(n -> {
            String id = n.path("challengeId").asText();
            JsonNode joined = challenges.get(id);
            challenges.put(id, n);
        });
        List<EmployeeInsightResponse.ChallengeInsight> challengeRows = challenges.values().stream()
                .map(n -> new EmployeeInsightResponse.ChallengeInsight(n.path("challengeId").asText(),
                        n.path("teamId").asText(), n.path("progressValue").asDouble(),
                        n.path("progressUnit").asText("POINTS"),
                        instant(n, n.hasNonNull("updatedAt") ? "updatedAt" : "joinedAt")))
                .sorted(Comparator.comparing(EmployeeInsightResponse.ChallengeInsight::updatedAt).reversed()).toList();
        List<EmployeeInsightResponse.BadgeInsight> badges = all.stream()
                .filter(n -> "BADGE".equals(n.path("kind").asText()))
                .map(n -> new EmployeeInsightResponse.BadgeInsight(n.path("badgeAwardId").asText(),
                        n.path("challengeId").asText(), n.path("badgeCode").asText(), instant(n, "awardedAt")))
                .sorted(Comparator.comparing(EmployeeInsightResponse.BadgeInsight::awardedAt).reversed()).toList();
        List<EmployeeInsightResponse.DailyActivity> trend = counts.entrySet().stream()
                .map(entry -> new EmployeeInsightResponse.DailyActivity(entry.getKey(), entry.getValue())).toList();
        List<EmployeeInsightResponse.ActivityInsight> activityPage = page.stream()
                .map(row -> new EmployeeInsightResponse.ActivityInsight(row.type(), row.time())).toList();
        return new EmployeeInsightResponse(from, to, activityType, trend,
                new EmployeeInsightResponse.ActivityPage(activityPage, limit, offset, end < activities.size()),
                streaks, challengeRows, badges);
    }

    public TeamInsightResponse team(UUID teamId, Instant start, Instant end) {
        List<JsonNode> contributions = store.findByPartition("TEAM#" + teamId, "PROGRESS#").stream()
                .filter(n -> within(instant(n, "updatedAt"), start, end)).toList();
        long participants = contributions.stream().map(n -> n.path("employeeId").asText()).distinct().count();
        if (participants < MIN_COHORT) return new TeamInsightResponse(start, end, true, null, Map.of());
        double average = contributions.stream().mapToDouble(n -> n.path("progressValue").asDouble()).average().orElse(0);
        return new TeamInsightResponse(start, end, false, Math.toIntExact(participants), Map.of("averageProgress", round(average)));
    }

    public static boolean validActivityType(String activityType) { return activityType == null || ACTIVITY_TYPES.contains(activityType); }
    private static boolean within(Instant value, Instant from, Instant to) { return !value.isBefore(from) && value.isBefore(to); }
    private static Instant instant(JsonNode node, String field) { return Instant.parse(node.path(field).asText()); }
    private static double round(double value) { return Math.round(value * 100.0) / 100.0; }
    private record ActivityRow(String type, Instant time) { }
}

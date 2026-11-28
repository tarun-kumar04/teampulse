package com.teampulse.insight.projection;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class InsightEventProjector {
    private static final Set<String> ACTIVITIES = Set.of("WALKING", "RUNNING", "CYCLING", "SWIMMING",
            "YOGA", "MEDITATION", "WORKOUT", "OTHER");
    private final InsightProjectionStore store;
    private final ObjectMapper mapper;

    public InsightEventProjector(InsightProjectionStore store, ObjectMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    public ApplyResult process(InsightEvent event) {
        validateCommon(event);
        JsonNode d = event.detail();
        long version = d.path("aggregateVersion").asLong();
        UUID eventId = uuid(d, "eventId");
        List<ProjectionItem> items = switch (event.detailType()) {
            case "ActivityCompleted.v1" -> activity(event, version);
            case "StreakUpdated.v1" -> streak(event, version);
            case "ChallengeJoined.v1" -> challengeJoined(event, version);
            case "ChallengeProgressUpdated.v1" -> challengeProgress(event, version);
            case "BadgeAwarded.v1" -> badge(event, version);
            case "HabitCreated.v1" -> habitCreated(event, version);
            case "HabitSharingChanged.v1" -> habitSharingChanged(event, version);
            case "HabitDeleted.v1" -> habitDeleted(event, version);
            default -> throw new EventRejectedException("Unsupported event type.");
        };
        return store.apply(eventId, items);
    }

    private List<ProjectionItem> activity(InsightEvent e, long version) {
        requireSource(e, "com.teampulse.eventtracking");
        JsonNode d = e.detail();
        UUID employeeId = uuid(d, "employeeId");
        UUID completionId = uuid(d, "completionId");
        requireAggregate(e, completionId.toString());
        if (version != 1) throw new EventRejectedException("Activity completion version must be 1.");
        String type = text(d, "activityType");
        if (!ACTIVITIES.contains(type)) throw new EventRejectedException("Unknown activity type.");
        String scope = text(d, "sharingScope");
        if (!Set.of("PRIVATE", "CHALLENGE").contains(scope)) throw new EventRejectedException("Invalid sharing scope.");
        Instant completedAt = instant(d, "completionTime");
        ObjectNode payload = mapper.createObjectNode().put("kind", "ACTIVITY")
                .put("completionId", completionId.toString()).put("activityType", type)
                .put("completionTime", completedAt.toString()).put("sharingScope", scope);
        return List.of(item("EMPLOYEE#" + employeeId, activityKey(completedAt, completionId), version,
                false, false, payload));
    }

    private List<ProjectionItem> streak(InsightEvent e, long version) {
        requireSource(e, "com.teampulse.eventtracking");
        JsonNode d = e.detail();
        UUID employeeId = uuid(d, "employeeId");
        UUID streakId = uuid(d, "streakId");
        requireAggregate(e, streakId.toString());
        long current = nonNegative(d, "currentCount");
        long best = nonNegative(d, "bestCount");
        if (best < current) throw new EventRejectedException("bestCount cannot be below currentCount.");
        ObjectNode payload = mapper.createObjectNode().put("kind", "STREAK")
                .put("streakId", streakId.toString()).put("currentCount", current).put("bestCount", best)
                .put("updatedAt", instant(d, "occurredAt").toString());
        return List.of(item("EMPLOYEE#" + employeeId, "STREAK#" + streakId, version, true, false, payload));
    }

    private List<ProjectionItem> challengeJoined(InsightEvent e, long version) {
        requireSource(e, "com.teampulse.challenge");
        JsonNode d = e.detail();
        UUID employeeId = uuid(d, "participantEmployeeId");
        UUID challengeId = uuid(d, "challengeId");
        requireAggregate(e, challengeId.toString());
        UUID participationId = uuid(d, "participationId");
        UUID teamId = uuid(d, "teamId");
        ObjectNode payload = mapper.createObjectNode().put("kind", "CHALLENGE")
                .put("challengeId", challengeId.toString()).put("participationId", participationId.toString())
                .put("teamId", teamId.toString()).put("status", "JOINED")
                .put("joinedAt", instant(d, "joinedAt").toString()).put("progressValue", 0).put("progressUnit", "POINTS");
        // The challenge aggregate version prevents an older join/rejoin from replacing newer state for this employee.
        return List.of(item("EMPLOYEE#" + employeeId, "CHALLENGE#" + challengeId, version,
            true, false, payload));
    }

    private List<ProjectionItem> challengeProgress(InsightEvent e, long version) {
        requireSource(e, "com.teampulse.challenge");
        JsonNode d = e.detail();
        UUID challengeId = uuid(d, "challengeId");
        UUID teamId = uuid(d, "teamId");
        UUID employeeId = uuid(d, "participantEmployeeId");
        requireAggregate(e, challengeId + ":" + employeeId);
        JsonNode progressNode = d.path("progressValue");
        double progress = progressNode.isNumber() ? progressNode.asDouble() : -1;
        if (!Double.isFinite(progress) || progress < 0) throw new EventRejectedException("progressValue is invalid.");
        String unit = text(d, "progressUnit");
        if (!Set.of("POINTS", "COMPLETIONS").contains(unit)) throw new EventRejectedException("Unknown progress unit.");
        Instant updatedAt = instant(d, "updatedAt");
        ObjectNode payload = mapper.createObjectNode().put("kind", "CHALLENGE_PROGRESS")
                .put("challengeId", challengeId.toString()).put("teamId", teamId.toString())
                .put("employeeId", employeeId.toString()).put("progressValue", progress)
                .put("progressUnit", unit).put("updatedAt", updatedAt.toString());
        return List.of(
                item("EMPLOYEE#" + employeeId, "PROGRESS#" + challengeId, version, true, false, payload),
                item("TEAM#" + teamId, "PROGRESS#" + challengeId + "#" + employeeId, version, true, false, payload));
    }

    private List<ProjectionItem> badge(InsightEvent e, long version) {
        requireSource(e, "com.teampulse.challenge");
        JsonNode d = e.detail();
        UUID employeeId = uuid(d, "employeeId");
        UUID awardId = uuid(d, "badgeAwardId");
        requireAggregate(e, awardId.toString());
        if (version != 1) throw new EventRejectedException("Badge award version must be 1.");
        UUID challengeId = uuid(d, "challengeId");
        String badgeCode = text(d, "badgeCode");
        if (!badgeCode.matches("[A-Z0-9_-]{1,48}")) throw new EventRejectedException("Invalid badge code.");
        ObjectNode payload = mapper.createObjectNode().put("kind", "BADGE")
                .put("badgeAwardId", awardId.toString()).put("challengeId", challengeId.toString())
                .put("badgeCode", badgeCode).put("awardedAt", instant(d, "awardedAt").toString());
        return List.of(item("EMPLOYEE#" + employeeId, "BADGE#" + awardId, version, false, false, payload));
    }

    private List<ProjectionItem> habitCreated(InsightEvent e, long version) {
        requireSource(e, "com.teampulse.habit");
        JsonNode d = e.detail();
        UUID habitId = uuid(d, "habitId");
        requireAggregate(e, habitId.toString());
        UUID owner = uuid(d, "ownerEmployeeId");
        if (!"PRIVATE".equals(text(d, "sharingScope"))) throw new EventRejectedException("HabitCreated must be private.");
        ObjectNode ownerPayload = mapper.createObjectNode().put("kind", "HABIT_OWNER")
            .put("habitId", habitId.toString()).put("ownerEmployeeId", owner.toString()).put("deleted", false);
        ObjectNode metadata = mapper.createObjectNode().put("kind", "HABIT_METADATA")
            .put("habitId", habitId.toString()).put("deleted", false);
        return List.of(item("HABIT#" + habitId, "OWNER", version, true, false, ownerPayload),
            item("HABIT#" + habitId, "META", version, true, false, metadata));
    }

    private List<ProjectionItem> habitSharingChanged(InsightEvent e, long version) {
        requireSource(e, "com.teampulse.habit");
        JsonNode d = e.detail();
        UUID habitId = uuid(d, "habitId");
        requireAggregate(e, habitId.toString());
        uuid(d, "shareId");
        uuid(d, "teamId");
        String change = text(d, "change");
        if (!Set.of("SHARED", "FIELDS_UPDATED", "REVOKED").contains(change)
            || !d.path("sharedFields").isArray()) throw new EventRejectedException("Invalid habit share metadata.");
        if (("REVOKED".equals(change) && !d.path("sharedFields").isEmpty())
                || (!"REVOKED".equals(change) && d.path("sharedFields").isEmpty()))
            throw new EventRejectedException("Shared field metadata does not match the change.");
        Set<String> seenFields = new java.util.HashSet<>();
        for (JsonNode field : d.path("sharedFields")) {
            if (!field.isTextual() || !Set.of("TITLE", "ACTIVITY_TYPE", "CADENCE").contains(field.asText())
                    || !seenFields.add(field.asText()))
            throw new EventRejectedException("Invalid shared habit field name.");
        }
        ObjectNode payload = mapper.createObjectNode().put("kind", "HABIT_METADATA")
                .put("habitId", habitId.toString()).put("deleted", false);
        ObjectNode share = mapper.createObjectNode().put("kind", "HABIT_SHARE_METADATA")
            .put("habitId", habitId.toString()).put("shareId", uuid(d, "shareId").toString())
            .put("teamId", uuid(d, "teamId").toString()).put("change", change);
        share.set("sharedFields", d.path("sharedFields").deepCopy());
        return List.of(item("HABIT#" + habitId, "META", version, true, false, payload),
            item("TEAM#" + uuid(d, "teamId"), "SHARE#" + habitId + "#" + uuid(d, "shareId"),
                version, true, false, share));
    }

    private List<ProjectionItem> habitDeleted(InsightEvent e, long version) {
        requireSource(e, "com.teampulse.habit");
        JsonNode d = e.detail();
        UUID habitId = uuid(d, "habitId");
        requireAggregate(e, habitId.toString());
        ObjectNode payload = mapper.createObjectNode().put("kind", "HABIT_METADATA")
                .put("habitId", habitId.toString()).put("deleted", true)
                .put("deletedAt", instant(d, "deletedAt").toString());
        ObjectNode ownerTombstone = mapper.createObjectNode().put("kind", "HABIT_OWNER")
            .put("habitId", habitId.toString()).put("deleted", true);
        return List.of(item("HABIT#" + habitId, "META", version, true, true, payload),
            item("HABIT#" + habitId, "OWNER", version, true, true, ownerTombstone));
    }

    private void validateCommon(InsightEvent event) {
        if (event == null || event.detail() == null || !event.detail().isObject()) {
            throw new EventRejectedException("Event detail must be an object.");
        }
        JsonNode d = event.detail();
        uuid(d, "eventId"); uuid(d, "correlationId");
        if (!d.path("eventVersion").isIntegralNumber() || d.path("eventVersion").asInt(-1) != 1)
            throw new EventRejectedException("Unsupported event version.");
        if (text(d, "aggregateId").isBlank() || nonNegative(d, "aggregateVersion") < 1) {
            throw new EventRejectedException("Aggregate metadata is invalid.");
        }
        instant(d, "occurredAt");
        if (event.detailType() == null || !event.detailType().endsWith(".v1")) {
            throw new EventRejectedException("Unsupported event contract.");
        }
    }

    private static void requireSource(InsightEvent e, String expected) {
        if (!expected.equals(e.source())) throw new EventRejectedException("Event source does not match its contract.");
    }
    private static void requireAggregate(InsightEvent e, String expected) {
        if (!expected.equals(text(e.detail(), "aggregateId"))) throw new EventRejectedException("Aggregate ID does not match the event.");
    }
    private static ProjectionItem item(String pk, String sk, long version, boolean versioned, boolean terminal, JsonNode payload) {
        return new ProjectionItem(pk, sk, version, versioned, terminal, payload);
    }
    private static String activityKey(Instant instant, UUID completionId) {
        return String.format("ACTIVITY#%012d-%09d#%s", instant.getEpochSecond(), instant.getNano(), completionId);
    }
    private static UUID uuid(JsonNode node, String field) {
        try {
            String value = text(node, field);
            UUID parsed = UUID.fromString(value);
            if (!parsed.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException();
            return parsed;
        } catch (RuntimeException ex) { throw new EventRejectedException("Invalid " + field + "."); }
    }
    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) throw new EventRejectedException("Missing " + field + ".");
        return value.asText();
    }
    private static long nonNegative(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() < 0)
            throw new EventRejectedException("Invalid " + field + ".");
        return value.asLong();
    }
    private static Instant instant(JsonNode node, String field) {
        try { return Instant.parse(text(node, field)); }
        catch (RuntimeException ex) { throw new EventRejectedException("Invalid " + field + "."); }
    }
}

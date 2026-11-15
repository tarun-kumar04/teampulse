package com.teampulse.eventtracking.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.teampulse.eventtracking.api.ActivityRequest;
import com.teampulse.eventtracking.api.ActivityResponses.Activity;
import com.teampulse.eventtracking.api.ActivityResponses.History;
import com.teampulse.eventtracking.api.ActivityResponses.Streak;
import com.teampulse.eventtracking.domain.Completion;
import com.teampulse.eventtracking.domain.StreakCalculator;
import com.teampulse.eventtracking.persistence.ActivityStore;
import com.teampulse.eventtracking.service.ActivityExceptions.Conflict;
import com.teampulse.eventtracking.service.ActivityExceptions.InvalidRequest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ActivityService {
    // Provisional v1 defaults pending product/privacy approval; OTHER is a category, not free text.
    public static final Set<String> ACTIVITY_TYPES = Set.of("WALKING", "RUNNING", "CYCLING", "SWIMMING",
            "YOGA", "MEDITATION", "WORKOUT", "OTHER");
    private final ActivityStore store;
    private final ObjectMapper mapper;
    private final Clock clock;

    public ActivityService(ActivityStore store, ObjectMapper mapper, ObjectProvider<Clock> clock) {
        this.store = store;
        this.mapper = mapper;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    @Transactional
    public Activity complete(UUID employeeId, ActivityRequest request, String key, UUID correlationId) {
        validateKey(key);
        if (employeeId == null || correlationId == null) throw new InvalidRequest("Authenticated identity and correlation are required.");
        UUID streakId = store.lockEmployee(employeeId);
        var existing = store.findByKey(employeeId, key);
        if (existing.isPresent()) {
            Completion saved = existing.get();
            if (request == null || !sameRequest(saved, request)) throw new Conflict("Idempotency-Key was already used for a different request.");
            return saved.response();
        }

        validateShape(request);
        Instant observedNow = clock.instant();
        Instant now = observedNow.truncatedTo(ChronoUnit.MICROS);
        if (request.completionTime().isBefore(Instant.EPOCH) || request.completionTime().isAfter(observedNow)) {
            throw new InvalidRequest("completionTime must be between 1970-01-01T00:00:00Z and now.");
        }
        // The projection is the only permitted owner evidence. No cross-service database reads.
        if (request.habitId() != null && !store.ownsActiveHabit(employeeId, request.habitId())) {
            throw new ActivityExceptions.HabitReferenceUnavailable();
        }
        Streak before = StreakCalculator.calculate(streakId, store.days(employeeId), now);
        Completion completion = new Completion(UUID.randomUUID(), employeeId, key, request.activityType(),
                request.completionTime(), request.timeZone(), request.completionTime().atZone(ZoneId.of(request.timeZone())).toLocalDate(),
                request.habitId(), request.challengeId(), request.teamId(), scope(request), UUID.randomUUID(),
                correlationId, now);
        store.insert(completion);
        emitCompletion(completion);
        Streak after = StreakCalculator.calculate(streakId, store.days(employeeId), now);
        if (before.currentCount() != after.currentCount() || before.bestCount() != after.bestCount()) {
            long version = store.nextStreakVersion(employeeId);
            UUID eventId = UUID.randomUUID();
            ObjectNode detail = common(eventId, correlationId, now, streakId, version);
            detail.put("employeeId", employeeId.toString());
            detail.put("streakId", streakId.toString());
            detail.put("currentCount", after.currentCount());
            detail.put("bestCount", after.bestCount());
            detail.put("triggerCompletionId", completion.completionId().toString());
            store.insertEvent(eventId, "StreakUpdated.v1", streakId, version, correlationId, now, detail);
        }
        return completion.response();
    }

    @Transactional(readOnly = true)
    public History history(UUID employeeId, int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0 || offset > 100000) {
            throw new InvalidRequest("limit must be 1-100 and offset must be 0-100000.");
        }
        return new History(store.history(employeeId, limit, offset).stream().map(Completion::response).toList(), limit, offset);
    }

    @Transactional(readOnly = true)
    public Streak streak(UUID employeeId) {
        UUID streakId = store.streakId(employeeId).orElse(null);
        return streakId == null ? new Streak(null, 0, 0, null, null)
                : StreakCalculator.calculate(streakId, store.days(employeeId), clock.instant());
    }

    private void emitCompletion(Completion c) {
        ObjectNode detail = common(c.eventId(), c.correlationId(), c.createdAt(), c.completionId(), 1);
        detail.put("completionId", c.completionId().toString());
        detail.put("employeeId", c.employeeId().toString());
        detail.put("activityType", c.activityType());
        detail.put("completionTime", c.completionTime().toString());
        if (c.habitId() != null) detail.put("habitId", c.habitId().toString());
        if (c.challengeId() != null) detail.put("challengeId", c.challengeId().toString());
        if (c.teamId() != null) detail.put("teamId", c.teamId().toString());
        detail.put("sharingScope", c.sharingScope());
        store.insertEvent(c.eventId(), "ActivityCompleted.v1", c.completionId(), 1, c.correlationId(), c.createdAt(), detail);
    }

    private ObjectNode common(UUID eventId, UUID correlationId, Instant now, UUID aggregateId, long version) {
        ObjectNode detail = mapper.createObjectNode();
        detail.put("eventId", eventId.toString());
        detail.put("eventVersion", 1);
        detail.put("correlationId", correlationId.toString());
        detail.put("occurredAt", now.toString());
        detail.put("aggregateId", aggregateId.toString());
        detail.put("aggregateVersion", version);
        return detail;
    }

    private static void validateKey(String key) {
        if (key == null || !key.matches("[\\x21-\\x7E]{1,128}")) {
            throw new InvalidRequest("Idempotency-Key must contain 1-128 printable non-space ASCII characters.");
        }
    }

    private static void validateShape(ActivityRequest r) {
        if (r == null || r.activityType() == null || !ACTIVITY_TYPES.contains(r.activityType())) {
            throw new InvalidRequest("activityType is not allowed.");
        }
        if (r.completionTime() == null || r.timeZone() == null || r.timeZone().length() > 128
                || !ZoneId.getAvailableZoneIds().contains(r.timeZone())) {
            throw new InvalidRequest("completionTime and a valid IANA timeZone are required.");
        }
        String scope = scope(r);
        if (!("PRIVATE".equals(scope) && r.challengeId() == null && r.teamId() == null)
                && !("CHALLENGE".equals(scope) && r.challengeId() != null)) {
            throw new InvalidRequest("PRIVATE excludes challenge/team IDs; CHALLENGE requires challengeId.");
        }
    }

    private static String scope(ActivityRequest r) { return r.sharingScope() == null ? "PRIVATE" : r.sharingScope(); }
    private static boolean sameRequest(Completion c, ActivityRequest r) {
        return c.activityType().equals(r.activityType()) && c.completionTime().equals(r.completionTime())
                && c.timeZone().equals(r.timeZone()) && Objects.equals(c.habitId(), r.habitId())
                && Objects.equals(c.challengeId(), r.challengeId()) && Objects.equals(c.teamId(), r.teamId())
                && c.sharingScope().equals(scope(r));
    }
}
package com.teampulse.eventtracking.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.eventtracking.domain.Completion;
import com.teampulse.eventtracking.domain.StreakCalculator.Day;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ActivityStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public ActivityStore(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** INSERT ON CONFLICT and row lock also serialize the first request for an employee. */
    public UUID lockEmployee(UUID employeeId) {
        jdbc.update("INSERT INTO event_tracking_employees (employee_id, streak_id) VALUES (?, ?) ON CONFLICT (employee_id) DO NOTHING",
                employeeId, UUID.randomUUID());
        return jdbc.queryForObject("SELECT streak_id FROM event_tracking_employees WHERE employee_id = ? FOR UPDATE",
                UUID.class, employeeId);
    }

    public Optional<Completion> findByKey(UUID employeeId, String key) {
        return jdbc.query("SELECT * FROM activity_completions WHERE employee_id = ? AND idempotency_key = ?",
                this::completion, employeeId, key).stream().findFirst();
    }

    public void insert(Completion c) {
        jdbc.update("""
                INSERT INTO activity_completions (completion_id, employee_id, idempotency_key, activity_type,
                                    completion_time, completion_nanos, time_zone, completion_day, habit_id, challenge_id, team_id, sharing_scope,
                                    event_id, correlation_id, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                                """, c.completionId(), c.employeeId(), c.idempotencyKey(), c.activityType(), utc(c.completionTime().truncatedTo(ChronoUnit.MICROS)), c.completionTime().getNano(),
                c.timeZone(), c.completionDay(), c.habitId(), c.challengeId(), c.teamId(), c.sharingScope(),
                c.eventId(), c.correlationId(), utc(c.createdAt()));
    }

    public List<Completion> history(UUID employeeId, int limit, int offset) {
        return jdbc.query("SELECT * FROM activity_completions WHERE employee_id = ? ORDER BY completion_time DESC, completion_nanos DESC, completion_id DESC LIMIT ? OFFSET ?",
                this::completion, employeeId, limit, offset);
    }

    public Optional<UUID> streakId(UUID employeeId) {
        return jdbc.query("SELECT streak_id FROM event_tracking_employees WHERE employee_id = ?",
                (rs, row) -> rs.getObject(1, UUID.class), employeeId).stream().findFirst();
    }

    public List<Day> days(UUID employeeId) {
        return jdbc.query("""
                SELECT completion_day, time_zone FROM (
                  SELECT DISTINCT ON (completion_day) completion_day, time_zone
                  FROM activity_completions WHERE employee_id = ?
                  ORDER BY completion_day, completion_time DESC, completion_nanos DESC, completion_id DESC
                ) days ORDER BY completion_day
                """, (rs, row) -> new Day(rs.getObject("completion_day", LocalDate.class), rs.getString("time_zone")), employeeId);
    }

    public long nextStreakVersion(UUID employeeId) {
        return jdbc.queryForObject("UPDATE event_tracking_employees SET streak_version = streak_version + 1 WHERE employee_id = ? RETURNING streak_version",
                Long.class, employeeId);
    }

    /** Locks an existing projection row against concurrent tombstones. */
    public boolean ownsActiveHabit(UUID employeeId, UUID habitId) {
        return jdbc.query("SELECT owner_employee_id, deleted FROM habit_owner_references WHERE habit_id = ? FOR UPDATE",
                (rs, row) -> employeeId.equals(rs.getObject("owner_employee_id", UUID.class)) && !rs.getBoolean("deleted"),
                habitId).stream().findFirst().orElse(false);
    }

    public void projectHabitCreated(UUID habitId, UUID owner, long version) {
        jdbc.update("""
                INSERT INTO habit_owner_references (habit_id, owner_employee_id, aggregate_version, deleted)
                VALUES (?, ?, ?, false)
                ON CONFLICT (habit_id) DO NOTHING
                """, habitId, owner, version);
    }

    public void projectHabitDeleted(UUID habitId, long version) {
        jdbc.update("""
                INSERT INTO habit_owner_references (habit_id, owner_employee_id, aggregate_version, deleted)
                VALUES (?, NULL, ?, true)
                ON CONFLICT (habit_id) DO UPDATE SET owner_employee_id = NULL, deleted = true,
                    aggregate_version = EXCLUDED.aggregate_version
                WHERE habit_owner_references.aggregate_version < EXCLUDED.aggregate_version
                """, habitId, version);
    }

    public void insertEvent(UUID eventId, String detailType, UUID aggregateId, long version,
                            UUID correlationId, Instant occurredAt, JsonNode detail) {
        try {
            jdbc.update("""
                    INSERT INTO event_tracking_outbox (event_id, source, detail_type, aggregate_id,
                        aggregate_version, correlation_id, occurred_at, detail)
                    VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
                    """, eventId, "com.teampulse.eventtracking", detailType, aggregateId, version,
                    correlationId, utc(occurredAt), mapper.writeValueAsString(detail));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize outbox event", e);
        }
    }

    /** Select one committed event while locking it against concurrent delivery workers. */
    public Optional<PendingOutboxEvent> findNextPendingEvent(Instant now) {
        return jdbc.query("""
                SELECT event_id, source, detail_type, detail, attempt_count
                FROM event_tracking_outbox
                WHERE published_at IS NULL AND terminal_failure_at IS NULL AND next_attempt_at <= ?
                ORDER BY occurred_at, event_id
                LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (rs, row) -> {
            try {
                return new PendingOutboxEvent(rs.getObject("event_id", UUID.class), rs.getString("source"),
                        rs.getString("detail_type"), mapper.readTree(rs.getString("detail")), rs.getInt("attempt_count"));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Could not read outbox event detail", e);
            }
        }, utc(now)).stream().findFirst();
    }

    public void markEventPublished(UUID eventId, Instant publishedAt) {
        jdbc.update("""
                UPDATE event_tracking_outbox
                SET published_at = ?, attempt_count = attempt_count + 1, last_error = NULL
                WHERE event_id = ? AND published_at IS NULL
                """, utc(publishedAt), eventId);
    }

    public void recordEventFailure(UUID eventId, Instant nextAttemptAt, Instant terminalFailureAt, String safeError) {
        jdbc.update("""
                UPDATE event_tracking_outbox
                SET attempt_count = attempt_count + 1, next_attempt_at = ?,
                    terminal_failure_at = ?, last_error = ?
                WHERE event_id = ? AND published_at IS NULL
                """, utc(nextAttemptAt), terminalFailureAt == null ? null : utc(terminalFailureAt), safeError, eventId);
    }

    public boolean requeueTerminalEvent(UUID eventId, Instant retryAt) {
        return jdbc.update("""
                UPDATE event_tracking_outbox
                SET attempt_count = 0, next_attempt_at = ?, terminal_failure_at = NULL, last_error = NULL
                WHERE event_id = ? AND published_at IS NULL AND terminal_failure_at IS NOT NULL
                """, utc(retryAt), eventId) == 1;
    }

    private Completion completion(ResultSet rs, int row) throws SQLException {
        return new Completion(rs.getObject("completion_id", UUID.class), rs.getObject("employee_id", UUID.class),
                rs.getString("idempotency_key"), rs.getString("activity_type"), instant(rs, "completion_time").truncatedTo(ChronoUnit.SECONDS).plusNanos(rs.getInt("completion_nanos")),
                rs.getString("time_zone"), rs.getObject("completion_day", LocalDate.class),
                rs.getObject("habit_id", UUID.class), rs.getObject("challenge_id", UUID.class),
                rs.getObject("team_id", UUID.class), rs.getString("sharing_scope"), rs.getObject("event_id", UUID.class),
                rs.getObject("correlation_id", UUID.class), instant(rs, "created_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }
    private static OffsetDateTime utc(Instant instant) { return instant.atOffset(ZoneOffset.UTC); }

    public record PendingOutboxEvent(UUID eventId, String source, String detailType, JsonNode detail,
                                     int attemptCount) { }
}
package com.teampulse.eventtracking;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.eventtracking.api.ActivityRequest;
import com.teampulse.eventtracking.service.ActivityService;
import com.teampulse.eventtracking.service.HabitReferenceProjector;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Import(ActivityPostgresIntegrationTest.FixedClock.class)
@ActiveProfiles("local")
@TestPropertySource(properties = "teampulse.jwt.local-secret=" + TestTokens.SECRET)
@Testcontainers(disabledWithoutDocker = true)
class ActivityPostgresIntegrationTest {
    static final Instant NOW = Instant.parse("2026-03-09T00:30:00Z");
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @TestConfiguration
    static class FixedClock {
        @Bean @Primary Clock testClock() { return Clock.fixed(NOW, ZoneOffset.UTC); }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired ActivityService service;
    @Autowired HabitReferenceProjector projector;
    UUID employee;
    String token;

    @BeforeEach
    void clean() throws Exception {
        jdbc.execute("TRUNCATE event_tracking_outbox, activity_completions, event_tracking_employees, habit_owner_references");
        employee = UUID.randomUUID();
        token = TestTokens.token(employee, "EMPLOYEE");
    }

    @Test
    void submissionReplayConflictHistoryAndOutboxAreConsistent() throws Exception {
        UUID correlation = UUID.randomUUID();
        String body = body("2026-03-08T23:59:59.123456789Z", "UTC");
        var firstResponse = mvc.perform(post("/v1/activity-completions").header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "one").header("X-Correlation-Id", correlation.toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(header().string("X-Correlation-Id", correlation.toString()))
                .andExpect(jsonPath("$.sharingScope").value("PRIVATE")).andReturn().getResponse().getContentAsString();
        JsonNode first = mapper.readTree(firstResponse);
        UUID retryCorrelation = UUID.randomUUID();
        var replayResponse = mvc.perform(post("/v1/activity-completions").header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", "one").header("X-Correlation-Id", retryCorrelation.toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn().getResponse();
        assertThat(replayResponse.getHeaders("X-Correlation-Id")).containsExactly(retryCorrelation.toString());
        assertThat(mapper.readTree(replayResponse.getContentAsString())).isEqualTo(first);
        mvc.perform(post("/v1/activity-completions").header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "one").contentType(MediaType.APPLICATION_JSON)
                        .content(body("2026-03-08T23:59:59.123456788Z", "UTC")))
                .andExpect(status().isConflict());
        mvc.perform(get("/v1/me/activity-completions?limit=1&offset=0").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].completionId").value(first.get("completionId").asText()))
                .andExpect(jsonPath("$.items[0].completionTime").value("2026-03-08T23:59:59.123456789Z"));
        mvc.perform(get("/v1/me/activity-completions").header("Authorization", "Bearer " + TestTokens.token(UUID.randomUUID(), "MANAGER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        assertThat(count("activity_completions")).isEqualTo(1);
        assertThat(count("event_tracking_outbox")).isEqualTo(2);
        var event = mapper.readTree(jdbc.queryForObject("SELECT detail::text FROM event_tracking_outbox WHERE detail_type='ActivityCompleted.v1'", String.class));
        assertThat(event.get("eventId").asText()).isEqualTo(first.get("eventId").asText());
        assertThat(event.get("correlationId").asText()).isEqualTo(correlation.toString());
        assertThat(event.get("employeeId").asText()).isEqualTo(employee.toString());
        assertThat(event.get("aggregateVersion").asInt()).isEqualTo(1);
        assertThat(event.has("habitId")).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_tracking_outbox WHERE published_at IS NULL", Integer.class)).isEqualTo(2);
    }

        @Test
        void realHttpValidationAndSelfOnlyStreak() throws Exception {
        String valid = body("2026-03-08T12:00:00Z", "UTC");
        mvc.perform(post("/v1/activity-completions").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(valid)).andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/v1/activity-completions").header("Authorization", "Bearer " + token).header("Idempotency-Key", "x")
                .contentType(MediaType.APPLICATION_JSON).content(body("2026-03-10T00:00:00Z", "UTC")))
            .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/v1/me/activity-completions?limit=0").header("Authorization", "Bearer " + token))
            .andExpect(status().isUnprocessableEntity());
        assertThat(count("activity_completions")).isZero();
        mvc.perform(post("/v1/activity-completions").header("Authorization", "Bearer " + token).header("Idempotency-Key", "x")
                .contentType(MediaType.APPLICATION_JSON).content(valid)).andExpect(status().isCreated());
        mvc.perform(get("/v1/me/streaks").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk()).andExpect(jsonPath("$.currentCount").value(1));
        String other = TestTokens.token(UUID.randomUUID(), "EMPLOYEE");
        mvc.perform(get("/v1/me/streaks").header("Authorization", "Bearer " + other))
            .andExpect(status().isOk()).andExpect(jsonPath("$.currentCount").value(0))
            .andExpect(jsonPath("$.streakId").doesNotExist());
        mvc.perform(post("/v1/activity-completions").header("Authorization", "Bearer " + other).header("Idempotency-Key", "x")
                .contentType(MediaType.APPLICATION_JSON).content(valid)).andExpect(status().isCreated());
        assertThat(count("activity_completions")).isEqualTo(2);
        }

    @Test
    void duplicateDaysOutOfOrderAndTimezoneBoundariesDriveStreaks() {
        submit("a", "2026-03-08T07:30:00Z", "America/Los_Angeles"); // March 7
        submit("b", "2026-03-08T10:30:00Z", "America/Los_Angeles"); // March 8, DST
        submit("c", "2026-03-08T11:30:00Z", "America/Los_Angeles"); // duplicate day
        submit("d", "2026-03-07T08:30:00Z", "America/Los_Angeles"); // March 7, older
        var streak = service.streak(employee);
        assertThat(streak.currentCount()).isEqualTo(2);
        assertThat(streak.bestCount()).isEqualTo(2);
        assertThat(streak.latestDay().toString()).isEqualTo("2026-03-08");
        assertThat(streak.timeZone()).isEqualTo("America/Los_Angeles");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_tracking_outbox WHERE detail_type='StreakUpdated.v1'", Integer.class)).isEqualTo(2);
        assertThat(count("activity_completions")).isEqualTo(4);
    }

    @Test
    void lateCompletionBridgesGapAndUpdatesBestAndCurrent() {
        submit("latest", "2026-03-08T12:00:00Z", "UTC");
        submit("oldest", "2026-03-06T12:00:00Z", "UTC");
        assertThat(service.streak(employee).currentCount()).isEqualTo(1);
        submit("middle", "2026-03-07T12:00:00Z", "UTC");
        assertThat(service.streak(employee).currentCount()).isEqualTo(3);
        assertThat(service.streak(employee).bestCount()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_tracking_outbox WHERE detail_type='StreakUpdated.v1'", Integer.class)).isEqualTo(2);
    }

    @Test
    void mostRecentCompletionOnLatestDaySelectsZoneForExpiry() {
        submit("utc", "2026-03-07T10:00:00Z", "UTC");
        assertThat(service.streak(employee).currentCount()).isZero(); // March 9 in UTC
        submit("west", "2026-03-08T07:00:00Z", "America/Los_Angeles"); // still March 7 locally
        var streak = service.streak(employee);
        assertThat(streak.latestDay().toString()).isEqualTo("2026-03-07");
        assertThat(streak.timeZone()).isEqualTo("America/Los_Angeles");
        assertThat(streak.currentCount()).isEqualTo(1); // March 8 locally
        assertThat(streak.bestCount()).isEqualTo(1);
    }

    @Test
    void ownerProjectionFailsClosedAndTombstoneCannotBeResurrected() throws Exception {
        UUID habit = UUID.randomUUID();
        String body = "{\"activityType\":\"YOGA\",\"completionTime\":\"2026-03-08T00:00:00Z\",\"timeZone\":\"UTC\",\"habitId\":\"" + habit + "\"}";
        mvc.perform(post("/v1/activity-completions").header("Authorization", "Bearer " + token).header("Idempotency-Key", "habit")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(header().string("Retry-After", "5"));
        assertThat(count("activity_completions")).isZero();
        projector.created(habit, UUID.randomUUID(), 1);
        mvc.perform(post("/v1/activity-completions").header("Authorization", "Bearer " + token).header("Idempotency-Key", "habit")
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        projector.deleted(habit, 2);
        projector.created(habit, employee, 1);
        assertThat(jdbc.queryForObject("SELECT deleted FROM habit_owner_references WHERE habit_id=?", Boolean.class, habit)).isTrue();
        UUID ownedHabit = UUID.randomUUID();
        projector.created(ownedHabit, employee, 1);
        mvc.perform(post("/v1/activity-completions").header("Authorization", "Bearer " + token).header("Idempotency-Key", "owned")
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace(habit.toString(), ownedHabit.toString())))
                .andExpect(status().isCreated());
    }

    @Test
    void failureWritingStreakOutboxRollsBackCompletionAndAllEvents() {
        jdbc.execute("CREATE FUNCTION reject_streak_test() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.detail_type = 'StreakUpdated.v1' THEN RAISE EXCEPTION 'test failure'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER reject_streak_test BEFORE INSERT ON event_tracking_outbox FOR EACH ROW EXECUTE FUNCTION reject_streak_test()");
        try {
            assertThatThrownBy(() -> submit("rollback", "2026-03-08T12:00:00Z", "UTC")).isInstanceOf(RuntimeException.class);
            assertThat(count("activity_completions")).isZero();
            assertThat(count("event_tracking_outbox")).isZero();
            assertThat(count("event_tracking_employees")).isZero();
        } finally {
            jdbc.execute("DROP TRIGGER reject_streak_test ON event_tracking_outbox");
            jdbc.execute("DROP FUNCTION reject_streak_test()");
        }
    }

    @Test
    void concurrentFirstRequestsWithSameKeyHaveOneCompletion() throws Exception {
        ActivityRequest request = new ActivityRequest("WALKING", Instant.parse("2026-03-08T12:00:00Z"), "UTC", null, null, null, null);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new java.util.concurrent.CountDownLatch(1);
            var a = executor.submit(() -> { start.await(); return service.complete(employee, request, "same", UUID.randomUUID()); });
            var b = executor.submit(() -> { start.await(); return service.complete(employee, request, "same", UUID.randomUUID()); });
            start.countDown();
            assertThat(a.get().completionId()).isEqualTo(b.get().completionId());
        }
        assertThat(count("activity_completions")).isEqualTo(1);
        assertThat(count("event_tracking_outbox")).isEqualTo(2);
    }

    private void submit(String key, String time, String zone) {
        service.complete(employee, new ActivityRequest("WALKING", Instant.parse(time), zone, null, null, null, null), key, UUID.randomUUID());
    }
    private int count(String table) { return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class); }
    private static String body(String time, String zone) {
        return "{\"activityType\":\"WALKING\",\"completionTime\":\"" + time + "\",\"timeZone\":\"" + zone + "\"}";
    }
}
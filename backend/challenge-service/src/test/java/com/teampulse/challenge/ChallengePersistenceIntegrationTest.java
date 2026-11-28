package com.teampulse.challenge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.teampulse.challenge.api.ActivityCompletedEvent;
import com.teampulse.challenge.api.CreateChallengeRequest;
import com.teampulse.challenge.domain.OutboxEventEntity;
import com.teampulse.challenge.repository.OutboxEventRepository;
import com.teampulse.challenge.service.ChallengeDomainService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@ActiveProfiles("local")
class ChallengePersistenceIntegrationTest {
    private static final String SECRET = "test-only-hs256-secret-at-least-32-bytes-long";
    private static final UUID TEAM_ID = UUID.fromString("223e4567-e89b-42d3-a456-426614174001");
    private static final UUID MANAGER_ID = UUID.fromString("223e4567-e89b-42d3-a456-426614174002");
    private static final UUID EMPLOYEE_ID = UUID.fromString("223e4567-e89b-42d3-a456-426614174003");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("teampulse_challenge").withUsername("teampulse").withPassword("test-password");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("TEAM_PULSE_LOCAL_JWT_SECRET", () -> SECRET);
    }

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ChallengeDomainService service;
    @Autowired private ObjectMapper objectMapper;
        @Autowired private OutboxEventRepository outbox;
        @Autowired private PlatformTransactionManager transactionManager;

    @BeforeEach
    void clearOwnedData() {
        jdbc.update("DELETE FROM challenge_idempotency");
        jdbc.update("DELETE FROM challenge_outbox_events");
        jdbc.update("DELETE FROM processed_activity_events");
        jdbc.update("DELETE FROM challenge_badge_awards");
        jdbc.update("DELETE FROM challenge_participations");
        jdbc.update("DELETE FROM challenge_badge_rules");
        jdbc.update("DELETE FROM challenges");
    }

    @Test
    void flywayPersistenceOutboxScoringAndBadgeAwardAreAtomic() {
        Instant now = Instant.now();
        CreateChallengeRequest request = new CreateChallengeRequest(TEAM_ID, "Walk together",
                now.minusSeconds(60), now.plusSeconds(3600), Set.of("WALKING"),
                new CreateChallengeRequest.ScoringRule(2),
                List.of(new CreateChallengeRequest.BadgeRuleRequest("FIRST_STEPS", 2)));
        var created = service.create(MANAGER_ID, Set.of("MANAGER"), Set.of(TEAM_ID), request,
                "create-int-1", UUID.randomUUID());
        var retried = service.create(MANAGER_ID, Set.of("MANAGER"), Set.of(TEAM_ID), request,
                "create-int-1", UUID.randomUUID());
        assertThat(retried.challengeId()).isEqualTo(created.challengeId());
        var joined = service.join(EMPLOYEE_ID, Set.of(TEAM_ID), created.challengeId(), true,
                "join-int-1", UUID.randomUUID());
        UUID completionId = UUID.randomUUID();
        service.processActivityCompleted(new ActivityCompletedEvent(UUID.randomUUID(), 1, UUID.randomUUID(), now,
                completionId, 1L, completionId, EMPLOYEE_ID, "WALKING", now, null, created.challengeId(), TEAM_ID,
                "CHALLENGE"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenges", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT progress_value FROM challenge_participations WHERE participation_id = ?",
                Long.class, joined.participationId())).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_badge_awards WHERE badge_code = 'FIRST_STEPS'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_outbox_events WHERE event_type = 'ChallengeJoined.v1'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_outbox_events WHERE event_type IN ('ChallengeProgressUpdated.v1', 'BadgeAwarded.v1')",
                Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT payload ->> 'detail-type' FROM challenge_outbox_events WHERE event_type = 'ChallengeJoined.v1'",
                String.class)).isEqualTo("ChallengeJoined.v1");
    }

        @Test
        void concurrentWorkersSkipAnAlreadyLockedOutboxEvent() {
                Instant occurredAt = Instant.now();
                UUID eventId = UUID.randomUUID();
                ObjectNode detail = objectMapper.createObjectNode();
                detail.put("eventId", eventId.toString());
                ObjectNode envelope = objectMapper.createObjectNode();
                envelope.put("source", "com.teampulse.challenge");
                envelope.put("detail-type", "ChallengeJoined.v1");
                envelope.set("detail", detail);
                outbox.saveAndFlush(new OutboxEventEntity(eventId, "CHALLENGE", TEAM_ID.toString(), 1,
                                "ChallengeJoined.v1", UUID.randomUUID(), occurredAt, envelope));

                TransactionTemplate firstWorker = new TransactionTemplate(transactionManager);
                TransactionTemplate secondWorker = new TransactionTemplate(transactionManager);
                secondWorker.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                firstWorker.executeWithoutResult(firstStatus -> {
                        assertThat(outbox.findNextPendingEvent(Instant.now())).get().extracting(OutboxEventEntity::getEventId)
                                        .isEqualTo(eventId);
                            Optional<OutboxEventEntity> secondClaim =
                                    secondWorker.execute(secondStatus -> outbox.findNextPendingEvent(Instant.now()));
                            assertThat(secondClaim).isEmpty();
                });
        }
}

package com.teampulse.challenge.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.challenge.api.ActivityCompletedEvent;
import com.teampulse.challenge.api.CreateChallengeRequest;
import com.teampulse.challenge.api.UpdateChallengeRequest;
import com.teampulse.challenge.domain.ChallengeStatus;
import com.teampulse.challenge.domain.BadgeRuleEntity;
import com.teampulse.challenge.domain.ChallengeEntity;
import com.teampulse.challenge.domain.OutboxEventEntity;
import com.teampulse.challenge.domain.ParticipationEntity;
import com.teampulse.challenge.repository.BadgeAwardRepository;
import com.teampulse.challenge.repository.BadgeRuleRepository;
import com.teampulse.challenge.repository.ChallengeRepository;
import com.teampulse.challenge.repository.IdempotencyRepository;
import com.teampulse.challenge.repository.OutboxEventRepository;
import com.teampulse.challenge.repository.ParticipationRepository;
import com.teampulse.challenge.repository.ProcessedActivityEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChallengeDomainServiceTest {
    private static final Instant NOW = Instant.parse("2026-01-15T12:00:00Z");
    private static final UUID CHALLENGE_ID = UUID.fromString("123e4567-e89b-42d3-a456-426614174001");
    private static final UUID TEAM_ID = UUID.fromString("123e4567-e89b-42d3-a456-426614174002");
    private static final UUID EMPLOYEE_ID = UUID.fromString("123e4567-e89b-42d3-a456-426614174003");

    @Mock private ChallengeRepository challenges;
    @Mock private BadgeRuleRepository badgeRules;
    @Mock private ParticipationRepository participations;
    @Mock private BadgeAwardRepository badgeAwards;
    @Mock private ProcessedActivityEventRepository processedEvents;
    @Mock private OutboxEventRepository outbox;
    @Mock private IdempotencyRepository idempotency;
    private ChallengeDomainService service;
    private ChallengeEntity challenge;
    private ParticipationEntity participation;

    @BeforeEach
    void setUp() {
        service = new ChallengeDomainService(challenges, badgeRules, participations, badgeAwards, processedEvents,
                outbox, idempotency, new ObjectMapper().findAndRegisterModules(), Clock.fixed(NOW, ZoneOffset.UTC));
        challenge = new ChallengeEntity(CHALLENGE_ID, TEAM_ID, EMPLOYEE_ID, "January movement",
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-02-01T00:00:00Z"), 5, NOW,
                List.of("WALKING"));
        participation = new ParticipationEntity(UUID.randomUUID(), CHALLENGE_ID, EMPLOYEE_ID, true, NOW);
    }

    @Test
    void scoresOnlyEnrolledEligibleChallengeActivityAndWritesProgressOutbox() {
        ActivityCompletedEvent event = event("WALKING", "CHALLENGE");
        when(challenges.findLockedById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(participations.findLocked(CHALLENGE_ID, EMPLOYEE_ID)).thenReturn(Optional.of(participation));
        when(badgeRules.findByChallengeIdOrderByMinimumProgressAsc(CHALLENGE_ID)).thenReturn(List.of());

        service.processActivityCompleted(event);

        assertEquals(5, participation.getProgressValue());
        assertEquals(1, participation.getProgressVersion());
        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outbox).save(captor.capture());
        assertEquals("ChallengeProgressUpdated.v1", captor.getValue().getEventType());
        assertEquals("com.teampulse.challenge", captor.getValue().getPayload().get("source").asText());
        assertEquals(captor.getValue().getEventId().toString(),
                captor.getValue().getPayload().at("/detail/eventId").asText());
        assertEquals(1, captor.getValue().getPayload().at("/detail/eventVersion").asInt());
        assertEquals(event.correlationId().toString(), captor.getValue().getPayload().at("/detail/correlationId").asText());
        assertEquals(CHALLENGE_ID + ":" + EMPLOYEE_ID,
                captor.getValue().getPayload().at("/detail/aggregateId").asText());
        assertEquals(1, captor.getValue().getPayload().at("/detail/aggregateVersion").asLong());
        assertEquals(5, captor.getValue().getPayload().at("/detail/progressValue").asLong());
        assertEquals("POINTS", captor.getValue().getPayload().at("/detail/progressUnit").asText());
        verify(processedEvents).save(any());
    }

    @Test
    void joiningEmitsChallengeJoinedWithCatalogFields() {
        UUID correlationId = UUID.randomUUID();
        when(challenges.findLockedById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(participations.findLocked(CHALLENGE_ID, EMPLOYEE_ID)).thenReturn(Optional.empty());

        service.join(EMPLOYEE_ID, Set.of(TEAM_ID), CHALLENGE_ID, true, "join-contract", correlationId);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outbox).save(captor.capture());
        OutboxEventEntity event = captor.getValue();
        assertEquals("ChallengeJoined.v1", event.getEventType());
        assertEquals(event.getEventId().toString(), event.getPayload().at("/detail/eventId").asText());
        assertEquals(correlationId.toString(), event.getPayload().at("/detail/correlationId").asText());
        assertEquals(CHALLENGE_ID.toString(), event.getPayload().at("/detail/aggregateId").asText());
        assertEquals(TEAM_ID.toString(), event.getPayload().at("/detail/teamId").asText());
        assertEquals(EMPLOYEE_ID.toString(), event.getPayload().at("/detail/participantEmployeeId").asText());
        assertEquals(NOW.toString(), event.getPayload().at("/detail/joinedAt").asText());
    }

    @Test
    void duplicateActivityEventDoesNotChangeProgress() {
        when(processedEvents.existsById(any())).thenReturn(true);

        service.processActivityCompleted(event("WALKING", "CHALLENGE"));

        assertEquals(0, participation.getProgressValue());
        verify(challenges, never()).findLockedById(any());
        verify(outbox, never()).save(any());
    }

    @Test
    void ineligibleActivityIsRecordedButDoesNotScore() {
        when(challenges.findLockedById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(participations.findLocked(CHALLENGE_ID, EMPLOYEE_ID)).thenReturn(Optional.of(participation));

        service.processActivityCompleted(event("RUNNING", "CHALLENGE"));

        assertEquals(0, participation.getProgressValue());
        verify(processedEvents).save(any());
        verify(outbox, never()).save(any());
    }

    @Test
    void awardsConfiguredBadgeWhenProgressCrossesItsThreshold() {
        when(challenges.findLockedById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(participations.findLocked(CHALLENGE_ID, EMPLOYEE_ID)).thenReturn(Optional.of(participation));
        when(badgeRules.findByChallengeIdOrderByMinimumProgressAsc(CHALLENGE_ID))
                .thenReturn(List.of(new BadgeRuleEntity(UUID.randomUUID(), CHALLENGE_ID, "MILESTONE_5", 5)));
        when(badgeAwards.existsByParticipationIdAndBadgeCode(participation.getId(), "MILESTONE_5")).thenReturn(false);

        service.processActivityCompleted(event("WALKING", "CHALLENGE"));

        verify(badgeAwards).save(any());
        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outbox, org.mockito.Mockito.times(2)).save(captor.capture());
        OutboxEventEntity badgeEvent = captor.getAllValues().get(1);
        assertEquals("BadgeAwarded.v1", badgeEvent.getEventType());
        assertEquals(badgeEvent.getEventId().toString(), badgeEvent.getPayload().at("/detail/eventId").asText());
        assertEquals(EMPLOYEE_ID.toString(), badgeEvent.getPayload().at("/detail/employeeId").asText());
        assertEquals(CHALLENGE_ID.toString(), badgeEvent.getPayload().at("/detail/challengeId").asText());
        assertEquals("MILESTONE_5", badgeEvent.getPayload().at("/detail/badgeCode").asText());
        assertEquals(NOW.toString(), badgeEvent.getPayload().at("/detail/awardedAt").asText());
    }

    @Test
    void teamProgressSuppressesSmallCohortsWithoutReturningTheirCount() {
        when(challenges.findByIdAndTeamIdIn(CHALLENGE_ID, Set.of(TEAM_ID))).thenReturn(Optional.of(challenge));
        when(participations.countByChallengeIdAndStatus(CHALLENGE_ID, "ACTIVE")).thenReturn(4L);

        var result = service.teamProgress(CHALLENGE_ID, Set.of(TEAM_ID), true);

        assertTrue(result.suppressed());
        assertNull(result.averageProgress());
        verify(participations, never()).averageProgress(CHALLENGE_ID);
    }

    @Test
    void teamProgressReturnsOnlyAggregateAfterMinimumCohort() {
        when(challenges.findByIdAndTeamIdIn(CHALLENGE_ID, Set.of(TEAM_ID))).thenReturn(Optional.of(challenge));
        when(participations.countByChallengeIdAndStatus(CHALLENGE_ID, "ACTIVE")).thenReturn(5L);
        when(participations.averageProgress(CHALLENGE_ID)).thenReturn(22.4);

        var result = service.teamProgress(CHALLENGE_ID, Set.of(TEAM_ID), true);

        assertFalse(result.suppressed());
        assertEquals(22L, result.averageProgress());
    }

    @Test
    void archivingChallengePreservesEntityButStopsFurtherScoring() {
        when(challenges.findLockedById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));

        var response = service.archiveForAdmin(CHALLENGE_ID);

        assertEquals(ChallengeStatus.ARCHIVED, response.status());
        assertEquals(ChallengeStatus.ARCHIVED, challenge.getStatus());
        assertFalse(challenge.accepts("WALKING", NOW));
        assertEquals(2L, challenge.getAggregateVersion());
    }

    @Test
    void startedChallengeAllowsNameOnlyEdit() {
        when(challenges.findLockedById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        UpdateChallengeRequest request = new UpdateChallengeRequest("Renamed challenge", null, null, null, null, null);

        var response = service.updateForAdmin(CHALLENGE_ID, request);

        assertEquals("Renamed challenge", response.name());
        assertEquals(ChallengeStatus.ACTIVE, response.status());
        assertEquals(2L, challenge.getAggregateVersion());
        verify(badgeRules, never()).deleteByChallengeId(CHALLENGE_ID);
    }

    @Test
    void startedChallengeRejectsConfigurationChanges() {
        when(challenges.findLockedById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        UpdateChallengeRequest request = new UpdateChallengeRequest("Renamed challenge",
                NOW.plusSeconds(3600), NOW.plusSeconds(7200), Set.of("RUNNING"), 10, List.of());

        assertThrows(ChallengeExceptions.Conflict.class, () -> service.updateForAdmin(CHALLENGE_ID, request));
        assertEquals("January movement", challenge.getName());
        verify(badgeRules, never()).deleteByChallengeId(CHALLENGE_ID);
    }

    @Test
    void archivedChallengeCannotBeEdited() {
        challenge.archive();
        when(challenges.findLockedById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        UpdateChallengeRequest request = new UpdateChallengeRequest("Renamed challenge", null, null, null, null, null);

        assertThrows(ChallengeExceptions.Conflict.class, () -> service.updateForAdmin(CHALLENGE_ID, request));
        assertEquals("January movement", challenge.getName());
    }

    @Test
    void managerCannotCreateChallengeForTeamOutsideTokenScope() {
        CreateChallengeRequest request = new CreateChallengeRequest(TEAM_ID, "Challenge",
                NOW, NOW.plusSeconds(3600), Set.of("WALKING"),
                new CreateChallengeRequest.ScoringRule(1), List.of());

        assertThrows(ChallengeExceptions.Forbidden.class, () -> service.create(EMPLOYEE_ID, Set.of("MANAGER"),
                Set.of(), request, "create-denied", UUID.randomUUID()));
        verify(challenges, never()).save(any());
    }

    @Test
    void employeeCannotJoinChallengeOutsideTheirTeamScope() {
        when(challenges.findLockedById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));

        assertThrows(ChallengeExceptions.NotFound.class, () -> service.join(EMPLOYEE_ID, Set.of(), CHALLENGE_ID,
                false, "join-denied", UUID.randomUUID()));
        verify(participations, never()).save(any());
    }

    @Test
    void managerCannotUseParticipantLeaderboardEvenWithEmployeeRole() {
        assertThrows(ChallengeExceptions.Forbidden.class, () -> service.leaderboard(EMPLOYEE_ID,
                Set.of("EMPLOYEE", "MANAGER"), Set.of(TEAM_ID), CHALLENGE_ID));
        verify(challenges, never()).findByIdAndTeamIdIn(any(), any());
    }

    private ActivityCompletedEvent event(String activityType, String sharingScope) {
        UUID completionId = UUID.randomUUID();
        return new ActivityCompletedEvent(UUID.randomUUID(), 1, UUID.randomUUID(), NOW, completionId, 1L,
                completionId, EMPLOYEE_ID, activityType, NOW, null, CHALLENGE_ID, TEAM_ID, sharingScope);
    }
}

package com.teampulse.challenge.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.teampulse.challenge.api.ActivityCompletedEvent;
import com.teampulse.challenge.api.CreateChallengeRequest;
import com.teampulse.challenge.api.ChallengeResponses.BadgeResponse;
import com.teampulse.challenge.api.ChallengeResponses.BadgeRuleResponse;
import com.teampulse.challenge.api.ChallengeResponses.ChallengeResponse;
import com.teampulse.challenge.api.ChallengeResponses.LeaderboardEntry;
import com.teampulse.challenge.api.ChallengeResponses.ParticipationResponse;
import com.teampulse.challenge.api.ChallengeResponses.TeamProgressResponse;
import com.teampulse.challenge.api.UpdateChallengeRequest;
import com.teampulse.challenge.domain.BadgeAwardEntity;
import com.teampulse.challenge.domain.BadgeRuleEntity;
import com.teampulse.challenge.domain.ChallengeEntity;
import com.teampulse.challenge.domain.ChallengeStatus;
import com.teampulse.challenge.domain.IdempotencyEntity;
import com.teampulse.challenge.domain.OutboxEventEntity;
import com.teampulse.challenge.domain.ParticipationEntity;
import com.teampulse.challenge.domain.ProcessedActivityEventEntity;
import com.teampulse.challenge.repository.BadgeAwardRepository;
import com.teampulse.challenge.repository.BadgeRuleRepository;
import com.teampulse.challenge.repository.ChallengeRepository;
import com.teampulse.challenge.repository.IdempotencyRepository;
import com.teampulse.challenge.repository.OutboxEventRepository;
import com.teampulse.challenge.repository.ParticipationRepository;
import com.teampulse.challenge.repository.ProcessedActivityEventRepository;
import com.teampulse.challenge.service.ChallengeExceptions.Conflict;
import com.teampulse.challenge.service.ChallengeExceptions.Forbidden;
import com.teampulse.challenge.service.ChallengeExceptions.InvalidRequest;
import com.teampulse.challenge.service.ChallengeExceptions.NotFound;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class ChallengeDomainService {
    private static final long TEAM_PRIVACY_THRESHOLD = 5;
    private static final Duration IDEMPOTENCY_RETENTION = Duration.ofHours(24);
    private static final int LEADERBOARD_LIMIT = 100;

    private final ChallengeRepository challenges;
    private final BadgeRuleRepository badgeRules;
    private final ParticipationRepository participations;
    private final BadgeAwardRepository badgeAwards;
    private final ProcessedActivityEventRepository processedEvents;
    private final OutboxEventRepository outbox;
    private final IdempotencyRepository idempotency;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ChallengeDomainService(ChallengeRepository challenges, BadgeRuleRepository badgeRules,
                                  ParticipationRepository participations, BadgeAwardRepository badgeAwards,
                                  ProcessedActivityEventRepository processedEvents, OutboxEventRepository outbox,
                                  IdempotencyRepository idempotency, ObjectMapper objectMapper, Clock clock) {
        this.challenges = challenges;
        this.badgeRules = badgeRules;
        this.participations = participations;
        this.badgeAwards = badgeAwards;
        this.processedEvents = processedEvents;
        this.outbox = outbox;
        this.idempotency = idempotency;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public ChallengeResponse create(UUID actor, Set<String> roles, Set<UUID> teamIds,
                                    CreateChallengeRequest request, String idempotencyKey, UUID correlationId) {
        if (!roles.contains("ADMIN") && (!roles.contains("MANAGER") || !teamIds.contains(request.teamId()))) {
            throw new Forbidden("A manager may create challenges only for their own team.");
        }
        String fingerprint = fingerprint("create", request);
        ChallengeResponse replay = replay(actor, "create", idempotencyKey, fingerprint, ChallengeResponse.class);
        if (replay != null) return replay;
        Instant now = clock.instant();
        if (!request.endAt().isAfter(now) || !request.endAt().isAfter(request.startAt())) {
            throw new InvalidRequest("Challenge endAt must be in the future and after startAt.");
        }

        UUID id = UUID.randomUUID();
        ChallengeEntity challenge = new ChallengeEntity(id, request.teamId(), actor, request.name().trim(),
                request.startAt(), request.endAt(), request.scoringRule().pointsPerActivity(), now,
                request.eligibleActivityTypes().stream().map(String::trim).sorted().toList());
        challenges.save(challenge);
        List<BadgeRuleResponse> badgeRuleResponses = new ArrayList<>();
        if (request.badgeRules() != null) {
            Set<String> codes = new java.util.HashSet<>();
            Set<Long> thresholds = new java.util.HashSet<>();
            for (CreateChallengeRequest.BadgeRuleRequest rule : request.badgeRules()) {
                String code = rule.badgeCode().trim();
                if (!codes.add(code) || !thresholds.add(rule.minimumProgress())) {
                    throw new InvalidRequest("Badge codes and progress thresholds must be unique within a challenge.");
                }
                badgeRules.save(new BadgeRuleEntity(UUID.randomUUID(), id, code, rule.minimumProgress()));
                badgeRuleResponses.add(new BadgeRuleResponse(code, rule.minimumProgress()));
            }
        }
        ChallengeResponse response = response(challenge, badgeRuleResponses);
        remember(actor, "create", idempotencyKey, fingerprint, response, now);
        return response;
    }

    @Transactional(readOnly = true)
    public List<ChallengeResponse> list(Set<UUID> teamIds) {
        if (teamIds.isEmpty()) {
            return List.of();
        }

        return challenges.findByTeamIdInAndStatusOrderByStartAtAsc(
                teamIds, ChallengeStatus.ACTIVE
        ).stream().map(this::response).toList();
    }

    @Transactional(readOnly = true)
    public List<ChallengeResponse> listAllForAdmin() {
        return challenges.findAllByOrderByStartAtAsc()
                .stream()
                .map(this::response)
                .toList();
    }

    @Transactional(readOnly = true)
    public ChallengeResponse get(UUID challengeId, Set<UUID> teamIds) {
        ChallengeEntity challenge = challenges
                .findByIdAndTeamIdInAndStatus(
                        challengeId, teamIds, ChallengeStatus.ACTIVE
                )
                .orElseThrow(NotFound::new);

        return response(challenge);
    }

    @Transactional(readOnly = true)
    public ChallengeResponse getForAdmin(UUID challengeId) {
        ChallengeEntity challenge = challenges.findById(challengeId)
                .orElseThrow(NotFound::new);

        return response(challenge);
    }

    @Transactional
    public ParticipationResponse join(UUID employeeId, Set<UUID> teamIds, UUID challengeId,
                                      boolean leaderboardOptIn, String idempotencyKey, UUID correlationId) {
        String fingerprint = fingerprint("join", List.of(challengeId, leaderboardOptIn));
        ParticipationResponse replay = replay(employeeId, "join", idempotencyKey, fingerprint,
                ParticipationResponse.class);
        if (replay != null) return replay;
        ChallengeEntity challenge = challenges.findLockedById(challengeId).orElseThrow(NotFound::new);
        requireTeamMember(challenge, teamIds);

        if (challenge.getStatus() == ChallengeStatus.ARCHIVED) {
            throw new Conflict("Challenge is archived and cannot accept new participants.");
        }

        Instant now = clock.instant();
        if (now.isBefore(challenge.getStartAt()) || now.isAfter(challenge.getEndAt())) {
            throw new Conflict("Challenge is not open for participation.");
        }
        ParticipationEntity participation = participations.findLocked(challengeId, employeeId).orElse(null);
        boolean joined = false;
        if (participation == null) {
            participation = new ParticipationEntity(UUID.randomUUID(), challengeId, employeeId, leaderboardOptIn, now);
            participations.save(participation);
            joined = true;
        } else if (!participation.isActive()) {
            participation.rejoin(leaderboardOptIn, now);
            joined = true;
        } else {
            participation.setLeaderboardOptIn(leaderboardOptIn);
        }
        if (joined) {
            UUID participationId = participation.getId();
            long version = challenge.nextAggregateVersion();
            emit("ChallengeJoined", challenge.getId().toString(), version, correlationId, now, detail -> {
                detail.put("challengeId", challenge.getId().toString());
                detail.put("participationId", participationId.toString());
                detail.put("participantEmployeeId", employeeId.toString());
                detail.put("teamId", challenge.getTeamId().toString());
                detail.put("joinedAt", now.toString());
            });
        }
        ParticipationResponse response = participationResponse(participation);
        remember(employeeId, "join", idempotencyKey, fingerprint, response, now);
        return response;
    }

    @Transactional
    public ParticipationResponse leave(UUID employeeId, UUID challengeId, String idempotencyKey) {
        String fingerprint = fingerprint("leave", challengeId);
        ParticipationResponse replay = replay(employeeId, "leave", idempotencyKey, fingerprint,
                ParticipationResponse.class);
        if (replay != null) return replay;
        ParticipationEntity participation = participations.findLocked(challengeId, employeeId)
                .orElseThrow(NotFound::new);
        Instant now = clock.instant();
        if (participation.isActive()) participation.leave(now);
        ParticipationResponse response = participationResponse(participation);
        remember(employeeId, "leave", idempotencyKey, fingerprint, response, now);
        return response;
    }

    @Transactional(readOnly = true)
    public List<ParticipationResponse> mine(UUID employeeId) {
        return participations.findByEmployeeIdOrderByJoinedAtDesc(employeeId).stream()
                .map(this::participationResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<BadgeResponse> myBadges(UUID employeeId) {
        return badgeAwards.findByEmployeeIdOrderByAwardedAtDesc(employeeId).stream()
                .map(award -> new BadgeResponse(award.getId(), award.getChallengeId(), award.getBadgeCode(), award.getAwardedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public TeamProgressResponse teamProgress(UUID challengeId, Set<UUID> teamIds, boolean managerAuthorized) {
        ChallengeEntity challenge = challenges.findByIdAndTeamIdIn(challengeId, teamIds).orElseThrow(NotFound::new);
        if (!managerAuthorized) throw new Forbidden("Manager authorization is required.");
        long count = participations.countByChallengeIdAndStatus(challengeId, "ACTIVE");
        if (count < TEAM_PRIVACY_THRESHOLD) return new TeamProgressResponse(challengeId, true, null, "POINTS");
        long average = Math.round(participations.averageProgress(challengeId));
        return new TeamProgressResponse(challenge.getId(), false, average, "POINTS");
    }

    @Transactional(readOnly = true)
    public List<LeaderboardEntry> leaderboard(UUID employeeId, Set<String> roles, Set<UUID> teamIds,
                                              UUID challengeId) {
        if (roles.contains("ADMIN")
                || roles.contains("MANAGER")
                || !roles.contains("EMPLOYEE")) {
            throw new Forbidden("This leaderboard is available only to employee participants.");
        }
        challenges.findByIdAndTeamIdIn(challengeId, teamIds).orElseThrow(NotFound::new);
        participations.findByChallengeIdAndEmployeeId(challengeId, employeeId)
                .filter(ParticipationEntity::isActive).orElseThrow(NotFound::new);
        List<ParticipationEntity> ranked = participations
                .findByChallengeIdAndStatusAndLeaderboardOptInTrueOrderByProgressValueDescJoinedAtAscEmployeeIdAsc(challengeId, "ACTIVE")
                .stream().limit(LEADERBOARD_LIMIT).toList();
        List<LeaderboardEntry> entries = new ArrayList<>();
        for (int i = 0; i < ranked.size(); i++) {
            ParticipationEntity participant = ranked.get(i);
            entries.add(new LeaderboardEntry(i + 1, participant.getEmployeeId(), participant.getProgressValue(), "POINTS"));
        }
        return entries;
    }

    /** Invoked by the Challenge-owned EventBridge/Lambda adapter for ActivityCompleted.v1. */
    @Transactional
    public void processActivityCompleted(ActivityCompletedEvent event) {
        validateEvent(event);
        if (processedEvents.existsById(event.eventId()) || processedEvents.existsByCompletionId(event.completionId())) return;
        if (event.challengeId() == null || !"CHALLENGE".equals(event.sharingScope())) {
            markProcessed(event);
            return;
        }
        ChallengeEntity challenge = challenges.findLockedById(event.challengeId()).orElse(null);
        if (challenge == null) {
            markProcessed(event);
            return;
        }
        if (processedEvents.existsById(event.eventId()) || processedEvents.existsByCompletionId(event.completionId())) return;
        ParticipationEntity participation = participations.findLocked(challenge.getId(), event.employeeId()).orElse(null);
        if (participation == null || !participation.isActive()
                || (event.teamId() != null && !event.teamId().equals(challenge.getTeamId()))
                || !challenge.accepts(event.activityType(), event.completionTime())) {
            markProcessed(event);
            return;
        }
        long newProgress = Math.addExact(participation.getProgressValue(), challenge.getPointsPerActivity());
        long progressVersion = participation.addProgress(challenge.getPointsPerActivity());
        Instant now = clock.instant();
        markProcessed(event);
        String progressAggregate = challenge.getId() + ":" + event.employeeId();
        emit("ChallengeProgressUpdated", progressAggregate, progressVersion, event.correlationId(), now, detail -> {
            detail.put("challengeId", challenge.getId().toString());
            detail.put("teamId", challenge.getTeamId().toString());
            detail.put("participantEmployeeId", event.employeeId().toString());
            detail.put("progressValue", newProgress);
            detail.put("progressUnit", "POINTS");
            detail.put("updatedAt", now.toString());
        });
        for (BadgeRuleEntity rule : badgeRules.findByChallengeIdOrderByMinimumProgressAsc(challenge.getId())) {
            if (newProgress >= rule.getMinimumProgress()
                    && !badgeAwards.existsByParticipationIdAndBadgeCode(participation.getId(), rule.getBadgeCode())) {
                BadgeAwardEntity award = new BadgeAwardEntity(UUID.randomUUID(), challenge.getId(), participation.getId(),
                        event.employeeId(), rule.getBadgeCode(), now);
                badgeAwards.save(award);
                emit("BadgeAwarded", award.getId().toString(), 1, event.correlationId(), now, detail -> {
                    detail.put("badgeAwardId", award.getId().toString());
                    detail.put("employeeId", event.employeeId().toString());
                    detail.put("challengeId", challenge.getId().toString());
                    detail.put("badgeCode", rule.getBadgeCode());
                    detail.put("awardedAt", now.toString());
                });
            }
        }
    }

    private void validateEvent(ActivityCompletedEvent event) {
        if (event == null || event.eventId() == null || event.eventVersion() == null || event.eventVersion() != 1
                || event.correlationId() == null || event.occurredAt() == null || event.aggregateId() == null
                || event.aggregateVersion() == null || event.completionId() == null || event.employeeId() == null
                || event.activityType() == null || event.activityType().isBlank() || event.activityType().length() > 64
                || event.completionTime() == null || !event.completionId().equals(event.aggregateId())
                || event.aggregateVersion() != 1
                || !("PRIVATE".equals(event.sharingScope()) || "CHALLENGE".equals(event.sharingScope()))) {
            throw new InvalidRequest("ActivityCompleted.v1 event does not match the published contract.");
        }
    }

    private void markProcessed(ActivityCompletedEvent event) {
        processedEvents.save(new ProcessedActivityEventEntity(event.eventId(), event.completionId(), clock.instant()));
    }

    private void requireTeamMember(ChallengeEntity challenge, Set<UUID> teamIds) {
        if (!teamIds.contains(challenge.getTeamId())) throw new NotFound();
    }

    private ParticipationResponse participationResponse(ParticipationEntity participation) {
        List<String> badges = badgeAwards.findByParticipationIdOrderByAwardedAtAsc(participation.getId()).stream()
                .map(BadgeAwardEntity::getBadgeCode).toList();
        return new ParticipationResponse(participation.getId(), participation.getChallengeId(), participation.getStatus(),
                participation.getProgressValue(), "POINTS", participation.isLeaderboardOptIn(), participation.getJoinedAt(),
                participation.getLeftAt(), badges);
    }

    private ChallengeResponse response(ChallengeEntity challenge) {
        return response(challenge, badgeRules.findByChallengeIdOrderByMinimumProgressAsc(challenge.getId()).stream()
                .map(rule -> new BadgeRuleResponse(rule.getBadgeCode(), rule.getMinimumProgress())).toList());
    }

    private ChallengeResponse response(
            ChallengeEntity challenge,
            List<BadgeRuleResponse> rules) {

        return new ChallengeResponse(
                challenge.getId(),
                challenge.getTeamId(),
                challenge.getName(),
                challenge.getStartAt(),
                challenge.getEndAt(),
                challenge.getEligibleActivityTypes(),
                challenge.getPointsPerActivity(),
                rules,
                challenge.getCreatedAt(),
                challenge.getStatus()
        );
    }

    private void emit(String eventName, String aggregateKey, long aggregateVersion, UUID correlationId,
                      Instant occurredAt, java.util.function.Consumer<ObjectNode> eventFields) {
        UUID eventId = UUID.randomUUID();
        ObjectNode detail = objectMapper.createObjectNode();
        detail.put("eventId", eventId.toString());
        detail.put("eventVersion", 1);
        detail.put("correlationId", correlationId.toString());
        detail.put("occurredAt", occurredAt.toString());
        detail.put("aggregateId", aggregateKey);
        detail.put("aggregateVersion", aggregateVersion);
        eventFields.accept(detail);
        ObjectNode envelope = objectMapper.createObjectNode();
        envelope.put("source", "com.teampulse.challenge");
        envelope.put("detail-type", eventName + ".v1");
        envelope.set("detail", detail);
        outbox.save(new OutboxEventEntity(eventId, "CHALLENGE", aggregateKey, aggregateVersion,
                eventName + ".v1", correlationId, occurredAt, envelope));
    }

    private <T> T replay(UUID employeeId, String operation, String key, String fingerprint, Class<T> type) {
        IdempotencyEntity prior = idempotency.findByEmployeeIdAndOperationAndIdempotencyKey(employeeId, operation, key)
                .orElse(null);
        if (prior == null || !prior.getExpiresAt().isAfter(clock.instant())) return null;
        if (!prior.getRequestFingerprint().equals(fingerprint)) {
            throw new Conflict("Idempotency-Key was already used with a different request.");
        }
        try {
            return objectMapper.readValue(prior.getResponseJson(), type);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored idempotency response is invalid.", exception);
        }
    }

    private void remember(UUID employeeId, String operation, String key, String fingerprint, Object response, Instant now) {
        try {
            idempotency.save(new IdempotencyEntity(employeeId, operation, key, fingerprint,
                    objectMapper.writeValueAsString(response), now, now.plus(IDEMPOTENCY_RETENTION)));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not store idempotency response.", exception);
        }
    }

    private String fingerprint(String operation, Object request) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((operation + ":" + objectMapper.writeValueAsString(request)).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException | JsonProcessingException exception) {
            throw new IllegalStateException("Could not fingerprint request.", exception);
        }
    }

    @Transactional
    public ChallengeResponse updateForAdmin(
            UUID challengeId,
            com.teampulse.challenge.api.UpdateChallengeRequest request) {

        ChallengeEntity challenge = challenges.findLockedById(challengeId)
                .orElseThrow(NotFound::new);

        if (challenge.getStatus() == ChallengeStatus.ARCHIVED) {
            throw new Conflict("Archived challenges cannot be edited.");
        }

        String name = request.name().trim();

        if (name.isBlank() || name.length() > 120) {
            throw new InvalidRequest("Challenge name must be between 1 and 120 characters.");
        }

        if (!request.hasConfigurationChanges()) {
            challenge.rename(name);
            return response(challenge);
        }

        if (!request.hasCompleteConfiguration()) {
            throw new InvalidRequest("All configuration fields must be supplied together.");
        }

        Instant now = clock.instant();

        if (!now.isBefore(challenge.getStartAt())
                || participations.countByChallengeId(challengeId) > 0 ) {
            throw new Conflict("Only the challenge name can be changed after it starts or has participants.");
        }

        if (!request.endAt().isAfter(now)
                || !request.endAt().isAfter(request.startAt())) {
            throw new InvalidRequest("Challenge endAt must be in the future and after startAt.");
        }

        List<String> activityTypes = request.eligibleActivityTypes().stream()
                .map(String::trim)
                .sorted()
                .toList();

        if (activityTypes.isEmpty()) {
            throw new InvalidRequest("At least one eligible activity type is required.");
        }

        validateBadgeRules(request.badgeRules());

        challenge.updateDetails(
                name,
                request.startAt(),
                request.endAt(),
                request.pointsPerActivity(),
                activityTypes
        );

        if (request.badgeRules() != null) {
            badgeRules.deleteByChallengeId(challengeId);
            for (CreateChallengeRequest.BadgeRuleRequest rule : request.badgeRules()) {
                badgeRules.save(new BadgeRuleEntity(
                        UUID.randomUUID(),
                        challengeId,
                        rule.badgeCode().trim(),
                        rule.minimumProgress()
                ));
            }
        }

        return response(challenge);
    }

    @Transactional
    public ChallengeResponse archiveForAdmin(UUID challengeId) {

        ChallengeEntity challenge = challenges.findLockedById(challengeId)
                .orElseThrow(NotFound::new);

        challenge.archive();

        return response(challenge);
    }

    private void validateBadgeRules(
            List<CreateChallengeRequest.BadgeRuleRequest> rules) {

        if (rules == null) {
            return;
        }

        Set<String> codes = new java.util.HashSet<>();
        Set<Long> thresholds = new java.util.HashSet<>();

        for (CreateChallengeRequest.BadgeRuleRequest rule : rules) {
            String code = rule.badgeCode().trim();

            if (!codes.add(code) || !thresholds.add(rule.minimumProgress())) {
                throw new InvalidRequest(
                        "Badge codes and progress thresholds must be unique within a challenge."
                );
            }
        }
    }
}

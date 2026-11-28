package com.teampulse.habit.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.habit.api.CreateHabitRequest;
import com.teampulse.habit.api.HabitResponse;
import com.teampulse.habit.api.PatchHabitRequest;
import com.teampulse.habit.domain.Habit;
import com.teampulse.habit.domain.HabitCreateIdempotency;
import com.teampulse.habit.domain.HabitCreateIdempotencyId;
import com.teampulse.habit.repository.HabitCreateIdempotencyRepository;
import com.teampulse.habit.repository.HabitShareRepository;
import com.teampulse.habit.repository.HabitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class HabitService {

    private static final Duration IDEMPOTENCY_WINDOW = Duration.ofHours(24);
    private static final Pattern PRINTABLE_ASCII = Pattern.compile("[\\x20-\\x7E]{1,128}");

    private final HabitRepository habitRepository;
    private final HabitShareRepository shareRepository;
    private final HabitCreateIdempotencyRepository idempotencyRepository;
    private final HabitLifecycleEventWriter eventWriter;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public HabitService(HabitRepository habitRepository,
                        HabitShareRepository shareRepository,
                        HabitCreateIdempotencyRepository idempotencyRepository,
                        HabitLifecycleEventWriter eventWriter,
                        ObjectMapper objectMapper,
                        Clock clock) {
        this.habitRepository = habitRepository;
        this.shareRepository = shareRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.eventWriter = eventWriter;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public CreateHabitResult create(UUID ownerEmployeeId, CreateHabitRequest request, String idempotencyKey,
                                    UUID correlationId) {
        String title = normalize(request.title());
        String activityType = normalize(request.activityType());
        String cadence = normalize(request.cadence());
        validateIdempotencyKey(idempotencyKey);

        Instant now = clock.instant();
        idempotencyRepository.deleteByExpiresAtLessThanEqual(now);
        String fingerprint = fingerprint(title, activityType, cadence);
        if (idempotencyKey != null) {
            HabitCreateIdempotencyId key = new HabitCreateIdempotencyId(ownerEmployeeId, idempotencyKey);
            var existing = idempotencyRepository.findById(key);
            if (existing.isPresent()) {
                HabitCreateIdempotency cached = existing.get();
                if (!MessageDigest.isEqual(
                        cached.getRequestFingerprint().getBytes(StandardCharsets.US_ASCII),
                        fingerprint.getBytes(StandardCharsets.US_ASCII))) {
                    throw new IdempotencyConflictException();
                }
                HabitResponse cachedResponse = readResponse(cached.getResponseJson());
                boolean shared = shareRepository.existsByHabitHabitIdAndRevokedAtIsNull(cached.getHabitId());
                return new CreateHabitResult(withVisibility(cachedResponse, shared), cached.getLocation());
            }
        }

        Habit habit = habitRepository.save(new Habit(UUID.randomUUID(), ownerEmployeeId,
                title, activityType, cadence, now));
        HabitResponse response = HabitResponse.from(habit, false);
        String location = "/v1/habits/" + habit.getHabitId();

        if (idempotencyKey != null) {
            idempotencyRepository.save(new HabitCreateIdempotency(
                    new HabitCreateIdempotencyId(ownerEmployeeId, idempotencyKey),
                    habit.getHabitId(), fingerprint, writeResponse(response), location,
                    now, now.plus(IDEMPOTENCY_WINDOW)));
        }
                eventWriter.habitCreated(habit, correlationId);
        return new CreateHabitResult(response, location);
    }

    @Transactional(readOnly = true)
    public List<HabitResponse> list(UUID ownerEmployeeId) {
        return habitRepository.findAllByOwnerEmployeeIdOrderByCreatedAtDescHabitIdAsc(ownerEmployeeId)
                .stream()
                .map(habit -> HabitResponse.from(habit,
                    shareRepository.existsByHabitHabitIdAndRevokedAtIsNull(habit.getHabitId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public HabitResponse get(UUID ownerEmployeeId, UUID habitId) {
        Habit habit = findOwned(ownerEmployeeId, habitId);
        return HabitResponse.from(habit, shareRepository.existsByHabitHabitIdAndRevokedAtIsNull(habitId));
    }

    @Transactional
    public HabitResponse update(UUID ownerEmployeeId, UUID habitId, PatchHabitRequest request) {
        if (!request.hasChanges()) {
            throw new BadRequestException("PATCH must include at least one supported field.");
        }
        Habit habit = findOwned(ownerEmployeeId, habitId);
        Instant updatedAt = clock.instant();
        if (!updatedAt.isAfter(habit.getUpdatedAt())) {
            updatedAt = habit.getUpdatedAt().plusMillis(1);
        }
        habit.update(normalizeNullable(request.getTitle()),
                normalizeNullable(request.getActivityType()),
            normalizeNullable(request.getCadence()), updatedAt);
        return HabitResponse.from(habit, shareRepository.existsByHabitHabitIdAndRevokedAtIsNull(habitId));
    }

    @Transactional
    public void delete(UUID ownerEmployeeId, UUID habitId) {
        delete(ownerEmployeeId, habitId, UUID.randomUUID());
    }

    @Transactional
    public void delete(UUID ownerEmployeeId, UUID habitId, UUID correlationId) {
        Habit habit = habitRepository.findOwnedForUpdate(habitId, ownerEmployeeId)
            .orElseThrow(HabitNotFoundException::new);
        eventWriter.habitDeleted(habit, clock.instant(), correlationId);
        idempotencyRepository.deleteByIdOwnerEmployeeIdAndHabitId(ownerEmployeeId, habitId);
        habitRepository.delete(habit);
    }

    private Habit findOwned(UUID ownerEmployeeId, UUID habitId) {
        return habitRepository.findByHabitIdAndOwnerEmployeeId(habitId, ownerEmployeeId)
                .orElseThrow(HabitNotFoundException::new);
    }

    private String writeResponse(HabitResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize idempotent response.", exception);
        }
    }

    private HabitResponse readResponse(String responseJson) {
        try {
            return objectMapper.readValue(responseJson, HabitResponse.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to read idempotent response.", exception);
        }
    }

    private HabitResponse withVisibility(HabitResponse response, boolean teamShared) {
        return new HabitResponse(response.habitId(), response.ownerEmployeeId(), response.title(),
                response.activityType(), response.cadence(), teamShared ? "TEAM_SHARED" : "PRIVATE",
                response.createdAt(), response.updatedAt());
    }

    private String fingerprint(String title, String activityType, String cadence) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] normalizedRequest = (title + "\u0000" + activityType + "\u0000" + cadence)
                    .getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(digest.digest(normalizedRequest));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }

    private void validateIdempotencyKey(String key) {
        if (key != null && !PRINTABLE_ASCII.matcher(key).matches()) {
            throw new BadRequestException("Idempotency-Key must be 1–128 printable ASCII characters.");
        }
    }

    private String normalize(String value) {
        return value.trim();
    }

    private String normalizeNullable(String value) {
        return value == null ? null : value.trim();
    }
}

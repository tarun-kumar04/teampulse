package com.teampulse.habit.service;

import com.teampulse.habit.api.HabitShareResponse;
import com.teampulse.habit.api.ShareHabitRequest;
import com.teampulse.habit.api.SharedHabitCollectionResponse;
import com.teampulse.habit.api.SharedHabitResponse;
import com.teampulse.habit.domain.Habit;
import com.teampulse.habit.domain.HabitShare;
import com.teampulse.habit.domain.SharedHabitField;
import com.teampulse.habit.repository.HabitRepository;
import com.teampulse.habit.repository.HabitShareRepository;
import com.teampulse.habit.security.IdentityAuthorizationClient;
import com.teampulse.habit.security.IdentityAuthorizationResult;
import com.teampulse.habit.security.IdentityUnavailableException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class SharedHabitService {

    private static final int CANDIDATES_PER_PAGE = 100;
    private static final int MAX_AUTHORIZATION_BATCHES_PER_REQUEST = 5;

    private final HabitRepository habitRepository;
    private final HabitShareRepository shareRepository;
    private final IdentityAuthorizationClient identityClient;
    private final HabitLifecycleEventWriter eventWriter;
    private final Clock clock;

    public SharedHabitService(HabitRepository habitRepository,
                              HabitShareRepository shareRepository,
                              IdentityAuthorizationClient identityClient,
                              HabitLifecycleEventWriter eventWriter,
                              Clock clock) {
        this.habitRepository = habitRepository;
        this.shareRepository = shareRepository;
        this.identityClient = identityClient;
        this.eventWriter = eventWriter;
        this.clock = clock;
    }

    @Transactional
    public ShareHabitResult share(UUID ownerEmployeeId, UUID habitId, UUID teamId, ShareHabitRequest request) {
        return share(ownerEmployeeId, habitId, teamId, request, UUID.randomUUID());
    }

    @Transactional
    public ShareHabitResult share(UUID ownerEmployeeId, UUID habitId, UUID teamId,
                                  ShareHabitRequest request, UUID correlationId) {
        Set<SharedHabitField> fields = validateFields(request);
        Habit habit = habitRepository.findOwnedForUpdate(habitId, ownerEmployeeId)
                .orElseThrow(SharedHabitNotFoundException::new);
        IdentityAuthorizationResult authorization = authorize(teamId, ownerEmployeeId, List.of(ownerEmployeeId));
        Long membershipVersion = authorization.ownerMembershipVersions().get(ownerEmployeeId);
        Long lifecycleGeneration = authorization.ownerLifecycleGenerations().get(ownerEmployeeId);
        if (membershipVersion == null) {
            throw new SharedHabitNotFoundException();
        }
        if (lifecycleGeneration == null || lifecycleGeneration <= 0) {
            throw new IdentityUnavailableException();
        }

        var existing = shareRepository.findByHabitHabitIdAndTeamIdAndRevokedAtIsNull(habitId, teamId);
        Instant now = clock.instant();
        if (existing.isPresent()) {
            HabitShare share = existing.get();
            Long storedLifecycleGeneration = share.getOwnerLifecycleGeneration();
            if (share.getOwnerMembershipVersion() > membershipVersion
                    || (storedLifecycleGeneration != null && storedLifecycleGeneration > lifecycleGeneration)) {
                throw new IdentityUnavailableException();
            }
            if (share.getOwnerMembershipVersion() == membershipVersion
                    && lifecycleGeneration.equals(storedLifecycleGeneration)) {
                if (share.getSharedFields().equals(fields)) {
                    return new ShareHabitResult(HabitShareResponse.from(share), false);
                }
                share.replaceFields(fields, now);
                eventWriter.sharingChanged(share, "FIELDS_UPDATED", HabitShareResponse.orderedFields(share), now,
                    correlationId);
                return new ShareHabitResult(HabitShareResponse.from(share), false);
            }
            share.revoke(ownerEmployeeId, now);
            eventWriter.sharingChanged(share, "REVOKED", List.of(), now, correlationId);
            shareRepository.flush();
        }

        HabitShare share = new HabitShare(UUID.randomUUID(), habit, teamId, membershipVersion,
            lifecycleGeneration, fields, now);
        shareRepository.save(share);
        eventWriter.sharingChanged(share, "SHARED", HabitShareResponse.orderedFields(share), now, correlationId);
        return new ShareHabitResult(HabitShareResponse.from(share), true);
    }

    @Transactional
    public void revoke(UUID ownerEmployeeId, UUID habitId, UUID teamId) {
        revoke(ownerEmployeeId, habitId, teamId, UUID.randomUUID());
    }

    @Transactional
    public void revoke(UUID ownerEmployeeId, UUID habitId, UUID teamId, UUID correlationId) {
        Habit habit = habitRepository.findOwnedForUpdate(habitId, ownerEmployeeId)
                .orElseThrow(SharedHabitNotFoundException::new);
        HabitShare share = shareRepository.findByHabitHabitIdAndTeamIdAndRevokedAtIsNull(habitId, teamId)
                .orElseThrow(SharedHabitNotFoundException::new);
        Instant now = clock.instant();
        share.revoke(ownerEmployeeId, now);
        eventWriter.sharingChanged(share, "REVOKED", List.of(), now, correlationId);
    }

    @Transactional(readOnly = true)
    public SharedHabitResponse get(UUID viewerEmployeeId, UUID teamId, UUID habitId) {
        HabitShare share = shareRepository.findByHabitHabitIdAndTeamIdAndRevokedAtIsNull(habitId, teamId)
                .orElseThrow(SharedHabitNotFoundException::new);
        IdentityAuthorizationResult authorization = authorize(teamId, viewerEmployeeId,
                List.of(share.getHabit().getOwnerEmployeeId()));
        Long currentOwnerVersion = authorization.ownerMembershipVersions()
                .get(share.getHabit().getOwnerEmployeeId());
        if (currentOwnerVersion == null || currentOwnerVersion != share.getOwnerMembershipVersion()) {
            throw new SharedHabitNotFoundException();
        }
        Long currentLifecycleGeneration = authorization.ownerLifecycleGenerations()
                .get(share.getHabit().getOwnerEmployeeId());
        if (currentLifecycleGeneration == null
            || !currentLifecycleGeneration.equals(share.getOwnerLifecycleGeneration())) {
            throw new SharedHabitNotFoundException();
        }
        return SharedHabitResponse.from(share);
    }

    @Transactional(readOnly = true)
    public SharedHabitCollectionResponse list(UUID viewerEmployeeId, UUID teamId, int limit, String opaqueCursor) {
        Cursor cursor = decodeCursor(opaqueCursor);
        long snapshotSequence = cursor == null
            ? shareRepository.findSnapshotSequence(teamId) : cursor.snapshotSequence();
        List<SharedHabitResponse> items = new ArrayList<>(limit);
        boolean finished = false;
        int batches = 0;

        while (batches < MAX_AUTHORIZATION_BATCHES_PER_REQUEST && !finished) {
                PageRequest pageRequest = PageRequest.of(0, CANDIDATES_PER_PAGE);
                List<HabitShare> candidates = cursor == null
                    ? shareRepository.findFirstCandidates(teamId, snapshotSequence, pageRequest)
                    : shareRepository.findCandidatesAfter(teamId, snapshotSequence,
                    cursor.lastSequence(), pageRequest);
            List<UUID> ownerIds = candidates.stream()
                    .map(share -> share.getHabit().getOwnerEmployeeId()).distinct().toList();
            IdentityAuthorizationResult authorization = authorize(teamId, viewerEmployeeId, ownerIds);
            batches++;

            if (candidates.isEmpty()) {
                finished = true;
                break;
            }

            boolean pageHasMore = candidates.size() == CANDIDATES_PER_PAGE;
            for (int index = 0; index < candidates.size(); index++) {
                HabitShare share = candidates.get(index);
                cursor = new Cursor(snapshotSequence, share.getShareSequence());
                UUID ownerId = share.getHabit().getOwnerEmployeeId();
                Long currentVersion = authorization.ownerMembershipVersions().get(ownerId);
                Long currentGeneration = authorization.ownerLifecycleGenerations().get(ownerId);
                if (currentVersion != null && currentVersion == share.getOwnerMembershipVersion()
                    && currentGeneration != null
                    && currentGeneration.equals(share.getOwnerLifecycleGeneration())) {
                    items.add(SharedHabitResponse.from(share));
                }
                if (items.size() >= limit) {
                    finished = !(index + 1 < candidates.size() || pageHasMore);
                    break;
                }
            }
            if (items.size() >= limit || !pageHasMore) {
                finished = items.size() >= limit ? finished : true;
            }
            if (items.size() >= limit) {
                break;
            }
        }

        String nextCursor = finished ? null : encodeCursor(cursor);
        return new SharedHabitCollectionResponse(List.copyOf(items), nextCursor);
    }

    private IdentityAuthorizationResult authorize(UUID teamId, UUID viewerEmployeeId,
                                                   Collection<UUID> ownerEmployeeIds) {
        IdentityAuthorizationResult result = identityClient.authorize(teamId, viewerEmployeeId, ownerEmployeeIds);
        if (result == null) {
            throw new IdentityUnavailableException();
        }
        if (!result.viewerAuthorized()) {
            throw new SharedHabitNotFoundException();
        }
        if (result.viewerMembershipVersion() == null || result.viewerMembershipVersion() < 0) {
            throw new IdentityUnavailableException();
        }
        return result;
    }

    private Set<SharedHabitField> validateFields(ShareHabitRequest request) {
        if (request == null || request.sharedFields() == null || request.sharedFields().isEmpty()
                || request.sharedFields().size() > SharedHabitField.values().length) {
            throw new BadRequestException("sharedFields must contain one or more supported fields.");
        }
        Set<SharedHabitField> fields = new LinkedHashSet<>(request.sharedFields());
        if (fields.size() != request.sharedFields().size()) {
            throw new BadRequestException("sharedFields must not contain duplicates.");
        }
        return fields;
    }

    private Cursor decodeCursor(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (value.length() > 128) {
            throw new BadRequestException("cursor has an invalid format.");
        }
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(value);
            if (decoded.length != 16) {
                throw new IllegalArgumentException();
            }
            java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(decoded);
            long snapshot = buffer.getLong();
            long last = buffer.getLong();
            if (snapshot < 0 || last < 0 || last > snapshot) {
                throw new IllegalArgumentException();
            }
            return new Cursor(snapshot, last);
        } catch (IllegalArgumentException exception) {
            throw new BadRequestException("cursor has an invalid format.");
        }
    }

    private String encodeCursor(Cursor cursor) {
        if (cursor == null) {
            return null;
        }
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(Long.BYTES * 2)
                .putLong(cursor.snapshotSequence()).putLong(cursor.lastSequence());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer.array());
    }

    private record Cursor(long snapshotSequence, long lastSequence) { }
}
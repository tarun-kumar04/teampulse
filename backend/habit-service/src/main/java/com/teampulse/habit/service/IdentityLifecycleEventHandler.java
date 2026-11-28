package com.teampulse.habit.service;

import com.teampulse.habit.domain.EmployeeDeactivatedEvent;
import com.teampulse.habit.domain.Habit;
import com.teampulse.habit.domain.HabitShare;
import com.teampulse.habit.domain.TeamMembershipChangedEvent;
import com.teampulse.habit.repository.HabitRepository;
import com.teampulse.habit.repository.HabitShareRepository;
import com.teampulse.habit.repository.IdentityEventOffsetRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Objects;
import java.util.UUID;

/** Transactional entry point for Identity lifecycle events delivered at least once. */
@Service
public class IdentityLifecycleEventHandler {

    private static final String TEAM_MEMBERSHIP_AGGREGATE = "TEAM_MEMBERSHIP";
    private static final String EMPLOYEE_AGGREGATE = "EMPLOYEE";

    private final HabitRepository habitRepository;
    private final HabitShareRepository shareRepository;
    private final IdentityEventOffsetRepository eventOffsetRepository;
    private final HabitLifecycleEventWriter eventWriter;
    private final Clock clock;

    public IdentityLifecycleEventHandler(HabitRepository habitRepository,
                                         HabitShareRepository shareRepository,
                                         IdentityEventOffsetRepository eventOffsetRepository,
                                         HabitLifecycleEventWriter eventWriter,
                                         Clock clock) {
        this.habitRepository = habitRepository;
        this.shareRepository = shareRepository;
        this.eventOffsetRepository = eventOffsetRepository;
        this.eventWriter = eventWriter;
        this.clock = clock;
    }

    @Transactional
    public void handle(TeamMembershipChangedEvent event) {
        validate(event);
        String aggregateKey = event.employeeId() + ":" + event.teamId();
        if (!eventOffsetRepository.advanceIfNewer(TEAM_MEMBERSHIP_AGGREGATE, aggregateKey,
                event.membershipVersion(), event.eventId())) {
            return;
        }
        if (event.change() != TeamMembershipChangedEvent.Change.REMOVED) {
            return;
        }

        for (UUID habitId : habitRepository.findHabitIdsByOwnerEmployeeId(event.employeeId())) {
            Habit habit = habitRepository.findOwnedForUpdate(habitId, event.employeeId()).orElse(null);
            if (habit == null) {
                continue;
            }
            shareRepository.findByHabitHabitIdAndTeamIdAndRevokedAtIsNull(habitId, event.teamId())
                    .filter(share -> share.getOwnerMembershipVersion() < event.membershipVersion())
                    .ifPresent(share -> revoke(share, event.employeeId(), event.correlationId()));
        }
    }

    @Transactional
    public void handle(EmployeeDeactivatedEvent event) {
        validate(event);
        String aggregateKey = event.employeeId().toString();
        long generation = event.lifecycleGeneration();
        if (!eventOffsetRepository.advanceIfNewer(EMPLOYEE_AGGREGATE, aggregateKey, generation, event.eventId())) {
            return;
        }

        for (UUID habitId : habitRepository.findHabitIdsByOwnerEmployeeId(event.employeeId())) {
            Habit habit = habitRepository.findOwnedForUpdate(habitId, event.employeeId()).orElse(null);
            if (habit == null) {
                continue;
            }
            shareRepository.findAllByHabitHabitIdAndOwnerLifecycleGenerationAndRevokedAtIsNullOrderByTeamId(
                            habitId, generation)
                    .forEach(share -> revoke(share, event.employeeId(), event.correlationId()));
        }
    }

    private void revoke(HabitShare share, UUID employeeId, UUID correlationId) {
        var revokedAt = clock.instant();
        share.revoke(employeeId, revokedAt);
        eventWriter.sharingChanged(share, "REVOKED", java.util.List.of(), revokedAt, correlationId);
    }

    private void validate(TeamMembershipChangedEvent event) {
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(event.eventId(), "eventId");
        Objects.requireNonNull(event.correlationId(), "correlationId");
        Objects.requireNonNull(event.employeeId(), "employeeId");
        Objects.requireNonNull(event.teamId(), "teamId");
        Objects.requireNonNull(event.change(), "change");
        if (event.membershipVersion() <= 0) {
            throw new IllegalArgumentException("membershipVersion must be positive.");
        }
    }

    private void validate(EmployeeDeactivatedEvent event) {
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(event.eventId(), "eventId");
        Objects.requireNonNull(event.correlationId(), "correlationId");
        Objects.requireNonNull(event.employeeId(), "employeeId");
        Objects.requireNonNull(event.deactivatedAt(), "deactivatedAt");
        if (event.lifecycleGeneration() == null || event.lifecycleGeneration() <= 0) {
            throw new IllegalArgumentException("lifecycleGeneration must be positive.");
        }
    }
}
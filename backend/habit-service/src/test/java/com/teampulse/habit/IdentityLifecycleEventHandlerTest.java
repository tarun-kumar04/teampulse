package com.teampulse.habit;

import com.teampulse.habit.domain.EmployeeDeactivatedEvent;
import com.teampulse.habit.domain.Habit;
import com.teampulse.habit.domain.HabitShare;
import com.teampulse.habit.domain.SharedHabitField;
import com.teampulse.habit.repository.HabitRepository;
import com.teampulse.habit.repository.HabitShareRepository;
import com.teampulse.habit.repository.IdentityEventOffsetRepository;
import com.teampulse.habit.service.HabitLifecycleEventWriter;
import com.teampulse.habit.service.IdentityLifecycleEventHandler;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IdentityLifecycleEventHandlerTest {

    private static final Instant NOW = Instant.parse("2026-11-20T12:00:00Z");

    @Test
    void revokesOnlyTheMatchingLifecycleGeneration() {
        Fixture fixture = new Fixture();
        HabitShare matchingShare = fixture.share(4L);
        when(fixture.offsets.advanceIfNewer("EMPLOYEE", fixture.owner.toString(), 4L, fixture.eventId))
                .thenReturn(true);
        when(fixture.habits.findHabitIdsByOwnerEmployeeId(fixture.owner)).thenReturn(List.of(fixture.habit.getHabitId()));
        when(fixture.habits.findOwnedForUpdate(fixture.habit.getHabitId(), fixture.owner))
                .thenReturn(Optional.of(fixture.habit));
        when(fixture.shares.findAllByHabitHabitIdAndOwnerLifecycleGenerationAndRevokedAtIsNullOrderByTeamId(
                fixture.habit.getHabitId(), 4L)).thenReturn(List.of(matchingShare));

        fixture.handler.handle(fixture.event(4L));

        assertThat(matchingShare.getRevokedAt()).isEqualTo(NOW);
        verify(fixture.writer).sharingChanged(matchingShare, "REVOKED", List.of(), NOW, fixture.correlationId);
    }

    @Test
    void staleGenerationDoesNotRevokeOrWriteAuditEvent() {
        Fixture fixture = new Fixture();
        when(fixture.offsets.advanceIfNewer("EMPLOYEE", fixture.owner.toString(), 3L, fixture.eventId))
                .thenReturn(true);
        when(fixture.habits.findHabitIdsByOwnerEmployeeId(fixture.owner)).thenReturn(List.of(fixture.habit.getHabitId()));
        when(fixture.habits.findOwnedForUpdate(fixture.habit.getHabitId(), fixture.owner))
                .thenReturn(Optional.of(fixture.habit));
        when(fixture.shares.findAllByHabitHabitIdAndOwnerLifecycleGenerationAndRevokedAtIsNullOrderByTeamId(
                fixture.habit.getHabitId(), 3L)).thenReturn(List.of());

        fixture.handler.handle(fixture.event(3L));

        verify(fixture.shares).findAllByHabitHabitIdAndOwnerLifecycleGenerationAndRevokedAtIsNullOrderByTeamId(
                fixture.habit.getHabitId(), 3L);
        verify(fixture.writer, never()).sharingChanged(any(), any(), any(), any(), any());
    }

    @Test
    void duplicateDeliveryIsSuppressedByEmployeeGenerationOffset() {
        Fixture fixture = new Fixture();
        when(fixture.offsets.advanceIfNewer("EMPLOYEE", fixture.owner.toString(), 2L, fixture.eventId))
                .thenReturn(true, false);
        when(fixture.habits.findHabitIdsByOwnerEmployeeId(fixture.owner)).thenReturn(List.of());

        fixture.handler.handle(fixture.event(2L));
        fixture.handler.handle(fixture.event(2L));

        verify(fixture.offsets, times(2)).advanceIfNewer("EMPLOYEE", fixture.owner.toString(), 2L,
                fixture.eventId);
        verify(fixture.habits, times(1)).findHabitIdsByOwnerEmployeeId(fixture.owner);
    }

    @Test
    void missingOrInvalidGenerationIsRejectedBeforeOffsetMutation() {
        Fixture fixture = new Fixture();

        assertThatThrownBy(() -> fixture.handler.handle(fixture.event(null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("lifecycleGeneration");
        assertThatThrownBy(() -> fixture.handler.handle(fixture.event(0L)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("lifecycleGeneration");

        verify(fixture.offsets, never()).advanceIfNewer(any(), any(), anyLong(), any());
    }

    private static final class Fixture {
        private final UUID owner = UUID.randomUUID();
        private final UUID eventId = UUID.randomUUID();
        private final UUID correlationId = UUID.randomUUID();
        private final UUID habitId = UUID.randomUUID();
        private final HabitRepository habits = mock(HabitRepository.class);
        private final HabitShareRepository shares = mock(HabitShareRepository.class);
        private final IdentityEventOffsetRepository offsets = mock(IdentityEventOffsetRepository.class);
        private final HabitLifecycleEventWriter writer = mock(HabitLifecycleEventWriter.class);
        private final Habit habit = new Habit(habitId, owner, "Goal", "WALKING", "DAILY", NOW);
        private final IdentityLifecycleEventHandler handler = new IdentityLifecycleEventHandler(habits, shares,
                offsets, writer, Clock.fixed(NOW, ZoneOffset.UTC));

        private HabitShare share(long generation) {
            return new HabitShare(UUID.randomUUID(), habit, UUID.randomUUID(), 1L, generation,
                    Set.of(SharedHabitField.TITLE), NOW);
        }

        private EmployeeDeactivatedEvent event(Long generation) {
            return new EmployeeDeactivatedEvent(eventId, correlationId, owner, NOW, generation);
        }
    }
}

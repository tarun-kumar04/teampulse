package com.teampulse.habit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.habit.api.CreateHabitRequest;
import com.teampulse.habit.api.PatchHabitRequest;
import com.teampulse.habit.domain.Habit;
import com.teampulse.habit.repository.HabitCreateIdempotencyRepository;
import com.teampulse.habit.repository.HabitShareRepository;
import com.teampulse.habit.repository.HabitRepository;
import com.teampulse.habit.service.HabitNotFoundException;
import com.teampulse.habit.service.HabitService;
import com.teampulse.habit.service.HabitLifecycleEventWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HabitServiceUnitTest {

    @Mock
    private HabitRepository habitRepository;

    @Mock
    private HabitCreateIdempotencyRepository idempotencyRepository;

    @Mock
    private HabitShareRepository shareRepository;

    @Mock
    private HabitLifecycleEventWriter eventWriter;

    private HabitService habitService;
    private final Instant now = Instant.parse("2026-11-18T12:00:00Z");

    @BeforeEach
    void setUp() {
        habitService = new HabitService(habitRepository, shareRepository, idempotencyRepository, eventWriter,
                new ObjectMapper(), Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void createsHabitWithAuthenticatedOwnerAndPrivateVisibility() {
        UUID owner = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        when(habitRepository.save(any(Habit.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = habitService.create(owner, new CreateHabitRequest(" Walk ", "WALKING", "DAILY"), null,
            correlationId);

        assertThat(result.response().ownerEmployeeId()).isEqualTo(owner);
        assertThat(result.response().visibility()).isEqualTo("PRIVATE");
        assertThat(result.response().title()).isEqualTo("Walk");
        assertThat(result.response().createdAt()).isEqualTo(now);
        verify(eventWriter).habitCreated(any(Habit.class), eq(correlationId));
        verify(idempotencyRepository).deleteByExpiresAtLessThanEqual(now);
    }

    @Test
    void retrievesOnlyByOwnerScopedRepositoryQuery() {
        UUID owner = UUID.randomUUID();
        UUID habitId = UUID.randomUUID();
        when(habitRepository.findByHabitIdAndOwnerEmployeeId(habitId, owner))
                .thenReturn(Optional.of(new Habit(habitId, owner, "Walk", "WALKING", "DAILY", now)));

        assertThat(habitService.get(owner, habitId).ownerEmployeeId()).isEqualTo(owner);
        verify(habitRepository).findByHabitIdAndOwnerEmployeeId(habitId, owner);
    }

    @Test
    void returnsSameNotFoundForMissingOrNotOwnedHabit() {
        UUID owner = UUID.randomUUID();
        UUID habitId = UUID.randomUUID();
        when(habitRepository.findByHabitIdAndOwnerEmployeeId(habitId, owner)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> habitService.get(owner, habitId)).isInstanceOf(HabitNotFoundException.class);
        assertThatThrownBy(() -> habitService.update(owner, habitId, patch("Changed")))
                .isInstanceOf(HabitNotFoundException.class);
        assertThatThrownBy(() -> habitService.delete(owner, habitId)).isInstanceOf(HabitNotFoundException.class);
    }

    private PatchHabitRequest patch(String title) {
        PatchHabitRequest patch = new PatchHabitRequest();
        patch.setTitle(title);
        return patch;
    }
}

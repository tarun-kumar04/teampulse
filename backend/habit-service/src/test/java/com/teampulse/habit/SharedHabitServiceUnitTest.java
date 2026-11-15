package com.teampulse.habit;

import com.teampulse.habit.domain.Habit;
import com.teampulse.habit.domain.HabitShare;
import com.teampulse.habit.domain.SharedHabitField;
import com.teampulse.habit.repository.HabitRepository;
import com.teampulse.habit.repository.HabitShareRepository;
import com.teampulse.habit.security.IdentityAuthorizationClient;
import com.teampulse.habit.security.IdentityAuthorizationResult;
import com.teampulse.habit.service.HabitLifecycleEventWriter;
import com.teampulse.habit.service.SharedHabitService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

class SharedHabitServiceUnitTest {

    @Test
    void collectionRequestProcessesAtMostFiveIdentityBatches() {
        HabitRepository habits = mock(HabitRepository.class);
        HabitShareRepository shares = mock(HabitShareRepository.class);
        IdentityAuthorizationClient identity = mock(IdentityAuthorizationClient.class);
        HabitLifecycleEventWriter eventWriter = mock(HabitLifecycleEventWriter.class);
        Instant now = Instant.parse("2026-11-18T12:00:00Z");
        UUID teamId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        List<HabitShare> candidates = java.util.stream.IntStream.range(0, 100)
                .mapToObj(index -> {
                    UUID ownerId = UUID.randomUUID();
                    Habit habit = new Habit(UUID.randomUUID(), ownerId, "Goal", "WALKING", "DAILY", now);
                    return new HabitShare(UUID.randomUUID(), habit, teamId, 7L, 1L,
                            Set.of(SharedHabitField.TITLE), now);
                })
                .toList();
        when(shares.findSnapshotSequence(teamId)).thenReturn(500L);
        when(shares.findFirstCandidates(eq(teamId), eq(500L), any(Pageable.class))).thenReturn(candidates);
        when(shares.findCandidatesAfter(eq(teamId), eq(500L), anyLong(), any(Pageable.class))).thenReturn(candidates);
        when(identity.authorize(eq(teamId), eq(viewerId), anyCollection()))
                .thenReturn(new IdentityAuthorizationResult(true, 3L, Map.of(), Map.of()));

        SharedHabitService service = new SharedHabitService(habits, shares, identity, eventWriter,
                Clock.fixed(now, ZoneOffset.UTC));
        var result = service.list(viewerId, teamId, 50, null);

        assertThat(result.items()).isEmpty();
        assertThat(result.nextCursor()).isNotBlank();
        verify(identity, times(5)).authorize(eq(teamId), eq(viewerId), anyCollection());
        verify(shares).findSnapshotSequence(teamId);
        verify(shares).findFirstCandidates(eq(teamId), eq(500L), any(Pageable.class));
        verify(shares, times(4)).findCandidatesAfter(eq(teamId), eq(500L), anyLong(), any(Pageable.class));
    }

    @Test
    void cursorUsesImmutableGrantOrderingAndContinuesSnapshotWithoutOverfillingLimit() {
        HabitRepository habits = mock(HabitRepository.class);
        HabitShareRepository shares = mock(HabitShareRepository.class);
        IdentityAuthorizationClient identity = mock(IdentityAuthorizationClient.class);
        HabitLifecycleEventWriter eventWriter = mock(HabitLifecycleEventWriter.class);
        Instant now = Instant.parse("2026-11-18T12:00:00Z");
        UUID teamId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        List<HabitShare> firstPage = java.util.stream.IntStream.range(0, 100)
                .mapToObj(index -> makeShare(teamId, now.minusSeconds(index), index))
                .toList();
        when(shares.findSnapshotSequence(teamId)).thenReturn(100L);
        firstPage.forEach(share -> ReflectionTestUtils.setField(share, "shareSequence",
                (long) firstPage.indexOf(share) + 1));
        HabitShare nextShare = makeShare(teamId, now.minusSeconds(100), 100);
        ReflectionTestUtils.setField(nextShare, "shareSequence", 101L);
        when(shares.findFirstCandidates(eq(teamId), eq(100L), any(Pageable.class))).thenReturn(firstPage);
        when(shares.findCandidatesAfter(eq(teamId), eq(100L), anyLong(), any(Pageable.class)))
                .thenReturn(List.of(nextShare));
        when(identity.authorize(eq(teamId), eq(viewerId), anyCollection())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            List<UUID> owners = ((java.util.Collection<UUID>) invocation.getArgument(2)).stream().distinct().toList();
            Map<UUID, Long> membership = owners.stream().collect(java.util.stream.Collectors.toMap(id -> id, id -> 1L));
                        return new IdentityAuthorizationResult(true, 1L, membership, membership);
        });
        SharedHabitService service = new SharedHabitService(habits, shares, identity, eventWriter,
                Clock.fixed(now, ZoneOffset.UTC));

        var firstResponse = service.list(viewerId, teamId, 100, null);
        assertThat(firstResponse.items()).hasSize(100);
        assertThat(firstResponse.nextCursor()).isNotBlank();
        verify(shares, never()).findCandidatesAfter(eq(teamId), eq(100L), anyLong(), any(Pageable.class));

        var secondResponse = service.list(viewerId, teamId, 100, firstResponse.nextCursor());
        assertThat(secondResponse.items()).hasSize(1);
        assertThat(secondResponse.nextCursor()).isNull();
        verify(shares).findCandidatesAfter(eq(teamId), eq(100L), eq(100L), any(Pageable.class));
    }

    private HabitShare makeShare(UUID teamId, Instant grantedAt, int index) {
        UUID ownerId = UUID.randomUUID();
        Habit habit = new Habit(UUID.randomUUID(), ownerId, "Goal " + index, "WALKING", "DAILY", grantedAt);
        HabitShare share = new HabitShare(UUID.randomUUID(), habit, teamId, 1L, 1L,
                Set.of(SharedHabitField.TITLE), grantedAt);
        ReflectionTestUtils.setField(share, "shareSequence", (long) index + 1);
        return share;
    }
}
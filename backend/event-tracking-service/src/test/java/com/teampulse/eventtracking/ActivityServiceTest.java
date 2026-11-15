package com.teampulse.eventtracking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.eventtracking.api.ActivityRequest;
import com.teampulse.eventtracking.domain.Completion;
import com.teampulse.eventtracking.persistence.ActivityStore;
import com.teampulse.eventtracking.service.ActivityExceptions.Conflict;
import com.teampulse.eventtracking.service.ActivityExceptions.HabitReferenceUnavailable;
import com.teampulse.eventtracking.service.ActivityExceptions.InvalidRequest;
import com.teampulse.eventtracking.service.ActivityService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class ActivityServiceTest {
    private static final Instant NOW = Instant.parse("2026-03-09T00:30:00Z");
    private final UUID employee = UUID.randomUUID();
    private final UUID correlation = UUID.randomUUID();
    private final ActivityStore store = mock(ActivityStore.class);
    private ActivityService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<Clock> clocks = mock(ObjectProvider.class);
        when(clocks.getIfAvailable(any())).thenReturn(Clock.fixed(NOW, ZoneOffset.UTC));
        service = new ActivityService(store, new ObjectMapper(), clocks);
        when(store.lockEmployee(employee)).thenReturn(UUID.randomUUID());
        when(store.findByKey(employee, "key")).thenReturn(Optional.empty());
    }

    @Test
    void validatesKeyFieldsTimeScopeAndPaging() {
        for (String key : List.of("", "has space", "é", "x".repeat(129))) {
            assertThatThrownBy(() -> service.complete(employee, request("WALKING", NOW, "UTC", null, null, null, null), key, correlation))
                    .isInstanceOf(InvalidRequest.class);
        }
        for (ActivityRequest r : List.of(
                request("walking", NOW, "UTC", null, null, null, null),
                request("WALKING", NOW.plusNanos(1), "UTC", null, null, null, null),
                request("WALKING", Instant.EPOCH.minusNanos(1), "UTC", null, null, null, null),
                request("WALKING", NOW, "+01:00", null, null, null, null),
                request("WALKING", NOW, "UTC", null, UUID.randomUUID(), null, "PRIVATE"),
                request("WALKING", NOW, "UTC", null, null, UUID.randomUUID(), "CHALLENGE"))) {
            assertThatThrownBy(() -> service.complete(employee, r, "key", correlation)).isInstanceOf(InvalidRequest.class);
        }
        assertThatThrownBy(() -> service.history(employee, 101, 0)).isInstanceOf(InvalidRequest.class);
        assertThatThrownBy(() -> service.history(employee, 1, -1)).isInstanceOf(InvalidRequest.class);
        verify(store, never()).insert(any());
    }

    @Test
    void rejectsUnavailableHabitWithoutWriting() {
        UUID habit = UUID.randomUUID();
        assertThatThrownBy(() -> service.complete(employee, request("YOGA", NOW, "UTC", habit, null, null, null), "key", correlation))
                .isInstanceOf(HabitReferenceUnavailable.class);
        verify(store, never()).insert(any());
    }

    @Test
    void replayReturnsOriginalAndConflictingPayloadIsRejected() {
        UUID eventId = UUID.randomUUID();
        Completion saved = new Completion(UUID.randomUUID(), employee, "key", "WALKING", NOW, "UTC",
                LocalDate.parse("2026-03-09"), null, null, null, "PRIVATE", eventId, correlation, NOW);
        when(store.findByKey(employee, "key")).thenReturn(Optional.of(saved));
        assertThat(service.complete(employee, request("WALKING", NOW, "UTC", null, null, null, null), "key", UUID.randomUUID()).eventId())
                .isEqualTo(eventId);
        assertThatThrownBy(() -> service.complete(employee, request("RUNNING", NOW, "UTC", null, null, null, null), "key", correlation))
                .isInstanceOf(Conflict.class);
        verify(store, never()).insert(any());
    }

    private static ActivityRequest request(String type, Instant time, String zone, UUID habit, UUID challenge, UUID team, String scope) {
        return new ActivityRequest(type, time, zone, habit, challenge, team, scope);
    }
}
package com.teampulse.habit;

import com.teampulse.habit.repository.HabitOutboxRepository;
import com.teampulse.habit.repository.HabitShareRepository;
import com.teampulse.habit.service.HabitRetentionCleanup;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class HabitRetentionCleanupTest {

    @Test
    void purgesExpiredRevokedSharesAndOnlyRetainedOutboxRows() {
        HabitShareRepository shares = mock(HabitShareRepository.class);
        HabitOutboxRepository outbox = mock(HabitOutboxRepository.class);
        Instant now = Instant.parse("2026-11-18T12:00:00Z");
        HabitRetentionCleanup cleanup = new HabitRetentionCleanup(shares, outbox, Clock.fixed(now, ZoneOffset.UTC));

        cleanup.purgeExpiredMetadata();

        Instant cutoff = now.minusSeconds(90L * 24 * 60 * 60);
        verify(shares).deleteRevokedBefore(cutoff);
        verify(outbox).deleteRetainedBefore(cutoff);
    }
}
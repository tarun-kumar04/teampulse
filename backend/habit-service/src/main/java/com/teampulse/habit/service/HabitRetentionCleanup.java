package com.teampulse.habit.service;

import com.teampulse.habit.repository.HabitOutboxRepository;
import com.teampulse.habit.repository.HabitShareRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;

@Component
public class HabitRetentionCleanup {

    private static final Duration RETENTION = Duration.ofDays(90);

    private final HabitShareRepository shareRepository;
    private final HabitOutboxRepository outboxRepository;
    private final Clock clock;

    public HabitRetentionCleanup(HabitShareRepository shareRepository,
                                 HabitOutboxRepository outboxRepository,
                                 Clock clock) {
        this.shareRepository = shareRepository;
        this.outboxRepository = outboxRepository;
        this.clock = clock;
    }

    @Scheduled(cron = "${teampulse.retention.cleanup-cron:0 10 2 * * *}")
    @Transactional
    public void purgeExpiredMetadata() {
        var cutoff = clock.instant().minus(RETENTION);
        shareRepository.deleteRevokedBefore(cutoff);
        outboxRepository.deleteRetainedBefore(cutoff);
    }
}
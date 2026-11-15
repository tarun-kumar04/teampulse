package com.teampulse.challenge.service;

import com.teampulse.challenge.repository.IdempotencyRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

@Component
public class IdempotencyRetentionCleanup {
    private final IdempotencyRepository idempotency;
    private final Clock clock;

    public IdempotencyRetentionCleanup(IdempotencyRepository idempotency, Clock clock) {
        this.idempotency = idempotency;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${teampulse.idempotency.cleanup-delay-ms:3600000}")
    @Transactional
    public void deleteExpiredSnapshots() {
        idempotency.deleteByExpiresAtBefore(clock.instant());
    }
}

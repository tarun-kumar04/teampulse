package com.teampulse.challenge.repository;

import com.teampulse.challenge.domain.IdempotencyEntity;
import com.teampulse.challenge.domain.IdempotencyEntity.Key;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.UUID;

public interface IdempotencyRepository extends JpaRepository<IdempotencyEntity, Key> {
    java.util.Optional<IdempotencyEntity> findByEmployeeIdAndOperationAndIdempotencyKey(
            UUID employeeId, String operation, String idempotencyKey);
    long deleteByExpiresAtBefore(Instant cutoff);
}

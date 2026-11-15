package com.teampulse.identity.repository;

import com.teampulse.identity.domain.IdentityOutboxEvent;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface IdentityOutboxRepository extends JpaRepository<IdentityOutboxEvent, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from IdentityOutboxEvent e where e.eventId = :id")
    Optional<IdentityOutboxEvent> findForUpdate(@Param("id") UUID id);

    @Query(value = """
            SELECT outbox_event.* FROM identity_outbox_events outbox_event
            WHERE outbox_event.published_at IS NULL AND outbox_event.terminal_failure_at IS NULL
              AND outbox_event.next_attempt_at <= :now
              AND NOT EXISTS (
                  SELECT 1 FROM identity_outbox_events prior
                  WHERE prior.aggregate_type = outbox_event.aggregate_type
                    AND prior.aggregate_id = outbox_event.aggregate_id
                    AND prior.aggregate_version < outbox_event.aggregate_version
                    AND prior.published_at IS NULL
              )
            ORDER BY outbox_event.occurred_at, outbox_event.aggregate_type,
                     outbox_event.aggregate_id, outbox_event.aggregate_version
            LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
      Optional<IdentityOutboxEvent> findNextPending(@Param("now") Instant now);
}

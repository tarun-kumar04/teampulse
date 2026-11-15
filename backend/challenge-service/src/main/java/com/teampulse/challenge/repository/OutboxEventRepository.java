package com.teampulse.challenge.repository;

import com.teampulse.challenge.domain.OutboxEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {
	@Query(value = """
			SELECT * FROM challenge_outbox_events
			WHERE published_at IS NULL AND terminal_failure_at IS NULL AND next_attempt_at <= :now
			ORDER BY occurred_at, event_id
			LIMIT 1 FOR UPDATE SKIP LOCKED
			""", nativeQuery = true)
	Optional<OutboxEventEntity> findNextPendingEvent(@Param("now") Instant now);
}

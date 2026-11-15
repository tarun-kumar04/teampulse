package com.teampulse.habit.repository;

import com.teampulse.habit.domain.HabitOutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import jakarta.persistence.LockModeType;

public interface HabitOutboxRepository extends JpaRepository<HabitOutboxEvent, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select e from HabitOutboxEvent e where e.eventId = :eventId")
	java.util.Optional<HabitOutboxEvent> findByIdForUpdate(@Param("eventId") UUID eventId);

	@Modifying
	    @Query("delete from HabitOutboxEvent e where e.occurredAt <= :cutoff "
		    + "and (e.publishedAt is not null or e.terminalFailureAt is not null)")
	int deleteRetainedBefore(@Param("cutoff") Instant cutoff);

	    @Lock(LockModeType.PESSIMISTIC_WRITE)
	    @Query("select e from HabitOutboxEvent e where e.publishedAt is null and e.terminalFailureAt is null "
		    + "and e.nextAttemptAt <= :now and not exists "
		    + "(select prior.eventId from HabitOutboxEvent prior where prior.aggregateType = e.aggregateType "
		    + "and prior.aggregateId = e.aggregateId and prior.aggregateVersion < e.aggregateVersion "
		    + "and prior.publishedAt is null) "
		    + "order by e.occurredAt, e.aggregateType, e.aggregateId, e.aggregateVersion")
	    List<HabitOutboxEvent> findNextReady(@Param("now") Instant now,
						 org.springframework.data.domain.Pageable pageable);
}
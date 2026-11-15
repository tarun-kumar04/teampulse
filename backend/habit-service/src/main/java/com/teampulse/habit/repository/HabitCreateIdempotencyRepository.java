package com.teampulse.habit.repository;

import com.teampulse.habit.domain.HabitCreateIdempotency;
import com.teampulse.habit.domain.HabitCreateIdempotencyId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.UUID;

public interface HabitCreateIdempotencyRepository
        extends JpaRepository<HabitCreateIdempotency, HabitCreateIdempotencyId> {

    long deleteByExpiresAtLessThanEqual(Instant now);

    long deleteByIdOwnerEmployeeIdAndHabitId(UUID ownerEmployeeId, UUID habitId);
}

package com.teampulse.habit.repository;

import com.teampulse.habit.domain.Habit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface HabitRepository extends JpaRepository<Habit, UUID> {

    List<Habit> findAllByOwnerEmployeeIdOrderByCreatedAtDescHabitIdAsc(UUID ownerEmployeeId);

    @Query("select h.habitId from Habit h where h.ownerEmployeeId = :ownerEmployeeId order by h.habitId")
    List<UUID> findHabitIdsByOwnerEmployeeId(@Param("ownerEmployeeId") UUID ownerEmployeeId);

    Optional<Habit> findByHabitIdAndOwnerEmployeeId(UUID habitId, UUID ownerEmployeeId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from Habit h where h.habitId = :habitId and h.ownerEmployeeId = :ownerEmployeeId")
    Optional<Habit> findOwnedForUpdate(@Param("habitId") UUID habitId,
                                       @Param("ownerEmployeeId") UUID ownerEmployeeId);

    long deleteByHabitIdAndOwnerEmployeeId(UUID habitId, UUID ownerEmployeeId);
}

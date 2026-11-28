package com.teampulse.habit.repository;

import com.teampulse.habit.domain.HabitShare;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface HabitShareRepository extends JpaRepository<HabitShare, UUID> {

        @Modifying
        @Query("delete from HabitShare s where s.revokedAt is not null and s.revokedAt <= :cutoff")
        int deleteRevokedBefore(@Param("cutoff") Instant cutoff);

    boolean existsByHabitHabitIdAndRevokedAtIsNull(UUID habitId);

    Optional<HabitShare> findByHabitHabitIdAndTeamIdAndRevokedAtIsNull(UUID habitId, UUID teamId);

    List<HabitShare> findAllByHabitHabitIdAndOwnerLifecycleGenerationAndRevokedAtIsNullOrderByTeamId(
            UUID habitId, long ownerLifecycleGeneration);

        List<HabitShare> findAllByHabitHabitIdAndRevokedAtIsNullOrderByTeamId(UUID habitId);

    @Query("select coalesce(max(s.shareSequence), 0) from HabitShare s "
            + "where s.teamId = :teamId and s.revokedAt is null")
    long findSnapshotSequence(@Param("teamId") UUID teamId);

    @Query("select s from HabitShare s join fetch s.habit h "
            + "where s.teamId = :teamId and s.revokedAt is null and s.shareSequence <= :snapshotSequence "
            + "order by s.shareSequence asc")
    List<HabitShare> findFirstCandidates(@Param("teamId") UUID teamId,
                                         @Param("snapshotSequence") long snapshotSequence, Pageable pageable);

    @Query("select s from HabitShare s join fetch s.habit h "
            + "where s.teamId = :teamId and s.revokedAt is null and s.shareSequence <= :snapshotSequence "
            + "and s.shareSequence > :cursorSequence "
            + "order by s.shareSequence asc")
    List<HabitShare> findCandidatesAfter(@Param("teamId") UUID teamId,
                                         @Param("snapshotSequence") long snapshotSequence,
                                         @Param("cursorSequence") long cursorSequence,
                                         Pageable pageable);
}
package com.teampulse.challenge.repository;

import com.teampulse.challenge.domain.ParticipationEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ParticipationRepository extends JpaRepository<ParticipationEntity, UUID> {
    Optional<ParticipationEntity> findByChallengeIdAndEmployeeId(UUID challengeId, UUID employeeId);
    List<ParticipationEntity> findByEmployeeIdOrderByJoinedAtDesc(UUID employeeId);
    List<ParticipationEntity> findByChallengeIdAndStatusOrderByProgressValueDescJoinedAtAsc(UUID challengeId, String status);
    long countByChallengeIdAndStatus(UUID challengeId, String status);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ParticipationEntity p where p.challengeId = :challengeId and p.employeeId = :employeeId")
    Optional<ParticipationEntity> findLocked(@Param("challengeId") UUID challengeId, @Param("employeeId") UUID employeeId);
    @Query("select avg(p.progressValue) from ParticipationEntity p where p.challengeId = :challengeId and p.status = 'ACTIVE'")
    Double averageProgress(@Param("challengeId") UUID challengeId);
    List<ParticipationEntity> findByChallengeIdAndStatusAndLeaderboardOptInTrueOrderByProgressValueDescJoinedAtAscEmployeeIdAsc(
            UUID challengeId, String status);
    long countByChallengeId(UUID challengeId);
}

package com.teampulse.challenge.repository;

import com.teampulse.challenge.domain.ChallengeEntity;
import com.teampulse.challenge.domain.ChallengeStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.QueryHint;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ChallengeRepository extends JpaRepository<ChallengeEntity, UUID> {

    List<ChallengeEntity> findByTeamIdInAndStatusOrderByStartAtAsc(
            Collection<UUID> teamIds,
            ChallengeStatus status
    );

    Optional<ChallengeEntity> findByIdAndTeamIdInAndStatus(
            UUID id,
            Collection<UUID> teamIds,
            ChallengeStatus status
    );

    List<ChallengeEntity> findAllByOrderByStartAtAsc();

    // Retain this because other service methods still use it.
    Optional<ChallengeEntity> findByIdAndTeamIdIn(
            UUID id,
            Collection<UUID> teamIds
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @org.springframework.data.jpa.repository.Query(
            "select c from ChallengeEntity c where c.id = :id"
    )
    Optional<ChallengeEntity> findLockedById(@Param("id") UUID id);
}

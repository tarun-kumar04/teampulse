package com.teampulse.challenge.repository;

import com.teampulse.challenge.domain.BadgeRuleEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BadgeRuleRepository extends JpaRepository<BadgeRuleEntity, UUID> {
    List<BadgeRuleEntity> findByChallengeIdOrderByMinimumProgressAsc(UUID challengeId);
    void deleteByChallengeId(UUID challengeId);
}

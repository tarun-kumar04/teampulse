package com.teampulse.challenge.repository;

import com.teampulse.challenge.domain.BadgeAwardEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BadgeAwardRepository extends JpaRepository<BadgeAwardEntity, UUID> {
    boolean existsByParticipationIdAndBadgeCode(UUID participationId, String badgeCode);
    List<BadgeAwardEntity> findByEmployeeIdOrderByAwardedAtDesc(UUID employeeId);
    List<BadgeAwardEntity> findByParticipationIdOrderByAwardedAtAsc(UUID participationId);
}

package com.teampulse.challenge.repository;

import com.teampulse.challenge.domain.ProcessedActivityEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ProcessedActivityEventRepository extends JpaRepository<ProcessedActivityEventEntity, UUID> {
    boolean existsByCompletionId(UUID completionId);
}

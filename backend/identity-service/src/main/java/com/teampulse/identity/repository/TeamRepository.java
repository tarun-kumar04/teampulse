package com.teampulse.identity.repository;

import com.teampulse.identity.domain.Team;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TeamRepository extends JpaRepository<Team, UUID> {

	List<Team> findAllByActiveTrueOrderByDisplayNameAsc();

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select t from Team t where t.teamId = :teamId")
	Optional<Team> findByIdForUpdate(@Param("teamId") UUID teamId);
}

package com.teampulse.identity.repository;

import com.teampulse.identity.domain.TeamMembership;
import com.teampulse.identity.domain.TeamMembershipId;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TeamMembershipRepository extends JpaRepository<TeamMembership, TeamMembershipId> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from TeamMembership m where m.id = :id")
    Optional<TeamMembership> findForUpdate(@Param("id") TeamMembershipId id);

    @Query("select m from TeamMembership m where m.id.employeeId = :employeeId and m.active = true")
    List<TeamMembership> findActiveByEmployee(@Param("employeeId") UUID employeeId);

    @Query("select m from TeamMembership m where m.id.employeeId = :employeeId and m.id.teamId = :teamId and m.active = true")
    Optional<TeamMembership> findActive(@Param("employeeId") UUID employeeId, @Param("teamId") UUID teamId);

    @Query("select m from TeamMembership m where m.id.employeeId = :employeeId and m.active = true order by m.id.teamId")
    List<TeamMembership> findAllActiveForEmployee(@Param("employeeId") UUID employeeId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from TeamMembership m where m.id.employeeId = :employeeId and m.active = true order by m.id.teamId")
    List<TeamMembership> findAllActiveForEmployeeForUpdate(@Param("employeeId") UUID employeeId);
}

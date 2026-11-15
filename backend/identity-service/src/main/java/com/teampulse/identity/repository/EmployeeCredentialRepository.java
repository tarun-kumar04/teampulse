package com.teampulse.identity.repository;

import com.teampulse.identity.domain.EmployeeCredential;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EmployeeCredentialRepository extends JpaRepository<EmployeeCredential, UUID> {

    Optional<EmployeeCredential> findByUsername(String username);

    @Query("select c from EmployeeCredential c where lower(trim(c.username)) = :username")
    List<EmployeeCredential> findByNormalizedUsername(@Param("username") String username);
}

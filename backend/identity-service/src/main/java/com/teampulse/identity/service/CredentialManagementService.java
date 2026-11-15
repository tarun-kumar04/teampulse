package com.teampulse.identity.service;

import com.teampulse.identity.domain.EmployeeCredential;
import com.teampulse.identity.repository.EmployeeCredentialRepository;
import com.teampulse.identity.repository.EmployeeRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class CredentialManagementService {
    private final EmployeeRepository employees;
    private final EmployeeCredentialRepository credentials;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public CredentialManagementService(EmployeeRepository employees,
                                       EmployeeCredentialRepository credentials,
                                       PasswordEncoder passwordEncoder,
                                       Clock clock) {
        this.employees = employees;
        this.credentials = credentials;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Transactional
    public EmployeeCredential createOrReset(UUID employeeId, String username, String rawPassword) {
        EmployeeCredential result;
        var employee = employees.findById(employeeId).orElseThrow(IdentityNotFoundException::new);
        if (!employee.isActive()) throw new IdentityBadRequestException("Employee is inactive.");

        String normalized = EmployeeCredential.normalizeUsername(username);
        if (normalized.isBlank()) throw new IdentityBadRequestException("Username is required.");

        var normalizedMatches = credentials.findByNormalizedUsername(normalized);
        var existing = normalizedMatches.size() == 1 ? normalizedMatches.get(0) : null;
        if (!normalizedMatches.isEmpty() && (existing == null || !existing.getEmployeeId().equals(employeeId))) {
            throw new IdentityBadRequestException("Username is already in use.");
        }

        EmployeeCredential credential = credentials.findById(employeeId).orElse(null);
        String hash = passwordEncoder.encode(rawPassword);
        Instant now = clock.instant();
        if (credential != null) {
            credential.updateCredentials(normalized, hash, now);
            result = credential;
        } else {
            result = credentials.save(new EmployeeCredential(employeeId, normalized, hash, true, now));
        }
        return result;
    }
}

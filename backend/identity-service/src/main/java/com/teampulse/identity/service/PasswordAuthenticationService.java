package com.teampulse.identity.service;

import com.teampulse.identity.domain.Employee;
import com.teampulse.identity.domain.EmployeeCredential;
import com.teampulse.identity.repository.EmployeeCredentialRepository;
import com.teampulse.identity.repository.EmployeeRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class PasswordAuthenticationService {

    private final EmployeeCredentialRepository credentials;
    private final EmployeeRepository employees;
    private final PasswordEncoder passwordEncoder;
    private final String dummyPasswordHash;

    public PasswordAuthenticationService(EmployeeCredentialRepository credentials,
                                         EmployeeRepository employees,
                                         PasswordEncoder passwordEncoder) {
        this.credentials = credentials;
        this.employees = employees;
        this.passwordEncoder = passwordEncoder;
        this.dummyPasswordHash = passwordEncoder.encode("unused-dummy-password");
    }

    @Transactional(readOnly = true)
    public UUID authenticate(String username, String password) {
        String normalized = EmployeeCredential.normalizeUsername(username);
        var matches = credentials.findByNormalizedUsername(normalized);
        EmployeeCredential credential = matches.size() == 1 ? matches.get(0) : null;

        boolean passwordMatches = credential == null
                ? passwordEncoder.matches(password, dummyPasswordHash)
                : credential.matchesPassword(password, passwordEncoder);

        if (credential == null
                || !credential.isEnabled()
                || !passwordMatches
                || employees.findById(credential.getEmployeeId())
                        .filter(Employee::isActive)
                        .isEmpty()) {
            throw new InvalidCredentialsException();
        }

        return credential.getEmployeeId();
    }
}

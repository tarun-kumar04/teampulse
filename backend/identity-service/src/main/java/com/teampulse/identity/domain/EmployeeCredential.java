package com.teampulse.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "employee_credentials")
public class EmployeeCredential {

    @Id
    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "username", nullable = false, unique = true, length = 150)
    private String username;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "password_changed_at", nullable = false)
    private Instant passwordChangedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected EmployeeCredential() { }

    public EmployeeCredential(UUID employeeId, String username, String passwordHash,
                              boolean enabled, Instant now) {
        this.employeeId = employeeId;
        this.username = normalizeUsername(username);
        this.passwordHash = passwordHash;
        this.enabled = enabled;
        this.passwordChangedAt = now;
        this.createdAt = now;
    }

    public static String normalizeUsername(String username) {
        if (username == null) return "";
        return username.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public UUID getEmployeeId() { return employeeId; }
    public String getUsername() { return username; }
    public boolean isEnabled() { return enabled; }

    public boolean matchesPassword(String password, PasswordEncoder passwordEncoder) {
        return passwordEncoder.matches(password, passwordHash);
    }

    public void updatePasswordHash(String passwordHash, Instant now) {
        this.passwordHash = passwordHash;
        this.passwordChangedAt = now;
    }

    public void updateCredentials(String username, String passwordHash, Instant now) {
        this.username = normalizeUsername(username);
        this.passwordHash = passwordHash;
        this.passwordChangedAt = now;
    }
}

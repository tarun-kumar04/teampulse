package com.teampulse.identity.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "employees")
public class Employee {

    @Id
    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "issuer_subject", nullable = false, unique = true, length = 255)
    private String issuerSubject;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "lifecycle_generation", nullable = false)
    private long lifecycleGeneration;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "employee_roles", joinColumns = @JoinColumn(name = "employee_id"))
    @Column(name = "role_name", nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private Set<EmployeeRole> roles = new LinkedHashSet<>();

    protected Employee() { }

    public Employee(UUID employeeId, String issuerSubject, boolean active,
                    Set<EmployeeRole> roles, Instant now) {
        this.employeeId = employeeId;
        this.issuerSubject = issuerSubject;
        this.active = active;
        this.lifecycleGeneration = 1;
        this.roles = new LinkedHashSet<>(roles);
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean setActive(boolean active, Instant now) {
        if (this.active == active) return false;
        this.active = active;
        lifecycleGeneration++;
        updatedAt = now;
        return true;
    }

    public void replaceRoles(Set<EmployeeRole> roles, Instant now) {
        this.roles.clear();
        this.roles.addAll(roles);
        updatedAt = now;
    }

    public UUID getEmployeeId() { return employeeId; }
    public String getIssuerSubject() { return issuerSubject; }
    public boolean isActive() { return active; }
    public long getLifecycleGeneration() { return lifecycleGeneration; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Set<EmployeeRole> getRoles() { return Set.copyOf(roles); }
}

package com.teampulse.challenge.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.IdClass;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@IdClass(IdempotencyEntity.Key.class)
@Table(name = "challenge_idempotency")
public class IdempotencyEntity {
    @Id @Column(name = "employee_id")
    private UUID employeeId;
    @Id @Column(name = "operation", length = 32)
    private String operation;
    @Id @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;
    @Column(name = "request_fingerprint", nullable = false, length = 64)
    private String requestFingerprint;
    @Column(name = "response_json", nullable = false, columnDefinition = "text")
    private String responseJson;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected IdempotencyEntity() { }
    public IdempotencyEntity(UUID employeeId, String operation, String idempotencyKey, String requestFingerprint,
                             String responseJson, Instant createdAt, Instant expiresAt) {
        this.employeeId = employeeId; this.operation = operation; this.idempotencyKey = idempotencyKey;
        this.requestFingerprint = requestFingerprint; this.responseJson = responseJson;
        this.createdAt = createdAt; this.expiresAt = expiresAt;
    }
    public UUID getEmployeeId() { return employeeId; }
    public String getOperation() { return operation; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestFingerprint() { return requestFingerprint; }
    public String getResponseJson() { return responseJson; }
    public Instant getExpiresAt() { return expiresAt; }

    public static class Key implements Serializable {
        private UUID employeeId;
        private String operation;
        private String idempotencyKey;
        public Key() { }
        @Override public boolean equals(Object other) {
            if (!(other instanceof Key key)) return false;
            return Objects.equals(employeeId, key.employeeId) && Objects.equals(operation, key.operation)
                    && Objects.equals(idempotencyKey, key.idempotencyKey);
        }
        @Override public int hashCode() { return Objects.hash(employeeId, operation, idempotencyKey); }
    }
}

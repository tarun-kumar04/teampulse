package com.teampulse.habit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class HabitCreateIdempotencyId implements Serializable {

    @Column(name = "owner_employee_id", nullable = false)
    private UUID ownerEmployeeId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    protected HabitCreateIdempotencyId() {
    }

    public HabitCreateIdempotencyId(UUID ownerEmployeeId, String idempotencyKey) {
        this.ownerEmployeeId = ownerEmployeeId;
        this.idempotencyKey = idempotencyKey;
    }

    public UUID getOwnerEmployeeId() {
        return ownerEmployeeId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof HabitCreateIdempotencyId that)) {
            return false;
        }
        return Objects.equals(ownerEmployeeId, that.ownerEmployeeId)
                && Objects.equals(idempotencyKey, that.idempotencyKey);
    }

    @Override
    public int hashCode() {
        return Objects.hash(ownerEmployeeId, idempotencyKey);
    }
}

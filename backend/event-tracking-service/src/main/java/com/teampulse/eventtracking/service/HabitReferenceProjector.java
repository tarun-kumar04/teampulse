package com.teampulse.eventtracking.service;

import com.teampulse.eventtracking.persistence.ActivityStore;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Trusted service-owned event adapter boundary; never expose these methods as employee APIs. */
@Service
public class HabitReferenceProjector {
    private final ActivityStore store;
    public HabitReferenceProjector(ActivityStore store) { this.store = store; }

    @Transactional
    public void created(UUID habitId, UUID ownerEmployeeId, long aggregateVersion) {
        requireValid(habitId, aggregateVersion);
        if (ownerEmployeeId == null || aggregateVersion != 1) throw new IllegalArgumentException("Invalid habit creation event.");
        store.projectHabitCreated(habitId, ownerEmployeeId, aggregateVersion);
    }

    @Transactional
    public void deleted(UUID habitId, long aggregateVersion) {
        requireValid(habitId, aggregateVersion);
        if (aggregateVersion < 2) throw new IllegalArgumentException("Invalid habit deletion version.");
        store.projectHabitDeleted(habitId, aggregateVersion);
    }

    private static void requireValid(UUID habitId, long version) {
        if (habitId == null || version < 1) throw new IllegalArgumentException("Invalid habit lifecycle event.");
    }
}
package com.teampulse.notification;

import java.util.UUID;

/** A provider may receive the same notification more than once after an uncertain failure. */
public interface DeliveryProvider {
    void deliver(UUID notificationId, UUID employeeId, String message);
}
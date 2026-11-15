package com.teampulse.notification;

import java.util.UUID;
import org.springframework.stereotype.Component;

/** Local simulation: accepts without network, credentials, output, or stored content. */
@Component
public class LocalDeliveryProvider implements DeliveryProvider {
    @Override public void deliver(UUID notificationId, UUID employeeId, String message) { }
}
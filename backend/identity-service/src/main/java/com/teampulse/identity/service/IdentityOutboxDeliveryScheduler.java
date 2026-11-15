package com.teampulse.identity.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "teampulse.eventbridge.enabled", havingValue = "true")
public class IdentityOutboxDeliveryScheduler {
    private final IdentityOutboxDeliveryService delivery;
    private final WorkloadOutboxTransport transport;

    public IdentityOutboxDeliveryScheduler(IdentityOutboxDeliveryService delivery, WorkloadOutboxTransport transport) {
        this.delivery = delivery;
        this.transport = transport;
    }

    @Scheduled(fixedDelayString = "${teampulse.eventbridge.poll-interval-ms:1000}")
    public void dispatchNext() {
        delivery.dispatchNext(transport);
    }
}
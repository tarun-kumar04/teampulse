package com.teampulse.eventtracking.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "teampulse.eventbridge.enabled", havingValue = "true")
public class OutboxDeliveryScheduler {
    private final OutboxDeliveryService delivery;

    public OutboxDeliveryScheduler(OutboxDeliveryService delivery) {
        this.delivery = delivery;
    }

    @Scheduled(fixedDelayString = "${teampulse.eventbridge.poll-interval-ms:1000}")
    public void dispatchNext() {
        delivery.dispatchNext();
    }
}
package com.teampulse.habit.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "teampulse.eventbridge.enabled", havingValue = "true")
public class HabitOutboxDeliveryScheduler {

    private final HabitOutboxDeliveryService deliveryService;
    private final HabitOutboxTransport transport;
    private final int batchSize;

    public HabitOutboxDeliveryScheduler(HabitOutboxDeliveryService deliveryService,
                                       HabitOutboxTransport transport,
                                       @Value("${teampulse.eventbridge.batch-size:10}") int batchSize) {
        this.deliveryService = deliveryService;
        this.transport = transport;
        this.batchSize = Math.max(1, batchSize);
    }

    @Scheduled(fixedDelayString = "${teampulse.eventbridge.publish-delay:1000}")
    public void publishReadyEvents() {
        for (int i = 0; i < batchSize; i++) {
            if (deliveryService.dispatchNext(transport) == OutboxDispatchResult.NOTHING_READY) {
                return;
            }
        }
    }
}
package com.teampulse.notification;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

/**
 * Entry point for a trusted EventBridge delivery adapter. Accepts the native EventBridge envelope and
 * delegates to the transactional processor; transport authentication and retry configuration belong
 * to the invoking adapter/runtime. Exceptions intentionally propagate so failed deliveries are retried.
 */
@Component
public class EventBridgeIngestionAdapter {
    private final EventProcessor processor;

    public EventBridgeIngestionAdapter(EventProcessor processor) {
        this.processor = processor;
    }

    public EventProcessor.Result handle(JsonNode eventBridgeEnvelope) {
        return processor.process(eventBridgeEnvelope);
    }
}

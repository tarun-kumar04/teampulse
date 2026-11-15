package com.teampulse.habit.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequestEntry;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResponse;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResultEntry;

import java.util.Set;

@Component
@ConditionalOnProperty(name = "teampulse.eventbridge.enabled", havingValue = "true")
public class AwsEventBridgeOutboxPublisher implements HabitOutboxTransport {

    private static final String SOURCE = "com.teampulse.habit";
    private static final Set<String> RETRYABLE_EVENT_ERRORS = Set.of(
            "InternalException", "InternalFailure", "RequestLimitExceeded", "ServiceUnavailable", "ThrottlingException");

    private final EventBridgeClient client;
    private final ObjectMapper objectMapper;
    private final String busName;

    public AwsEventBridgeOutboxPublisher(EventBridgeClient client, ObjectMapper objectMapper,
                                         @Value("${teampulse.eventbridge.bus-name:default}") String busName) {
        this.client = client;
        this.objectMapper = objectMapper;
        this.busName = busName;
    }

    @Override
    public void publish(HabitOutboxMessage message) {
        final String detail;
        try {
            detail = objectMapper.writeValueAsString(message.payload());
        } catch (JsonProcessingException failure) {
            throw new OutboxPublishException("INVALID_EVENT_DETAIL", false, failure);
        }

        try {
            PutEventsResponse response = client.putEvents(PutEventsRequest.builder()
                    .entries(PutEventsRequestEntry.builder()
                            .eventBusName(busName)
                            .source(SOURCE)
                            .detailType(message.eventType())
                            .detail(detail)
                            .build())
                    .build());
            if (response.failedEntryCount() > 0) {
                PutEventsResultEntry failed = response.entries().stream()
                        .filter(entry -> entry.errorCode() != null)
                        .findFirst().orElse(null);
                String code = failed == null ? "UNKNOWN_EVENTBRIDGE_FAILURE" : failed.errorCode();
                throw new OutboxPublishException(code, RETRYABLE_EVENT_ERRORS.contains(code), null);
            }
        } catch (OutboxPublishException failure) {
            throw failure;
        } catch (SdkException failure) {
            throw new OutboxPublishException(errorCode(failure), retryableSdkError(failure), failure);
        }
    }

    private static boolean retryableSdkError(SdkException failure) {
        if (failure instanceof AwsServiceException service) {
            int status = service.statusCode();
            return status == 429 || status >= 500 || failure.retryable();
        }
        return failure.retryable();
    }

    private static String errorCode(SdkException failure) {
        if (failure instanceof AwsServiceException service && service.awsErrorDetails() != null
                && service.awsErrorDetails().errorCode() != null) {
            return service.awsErrorDetails().errorCode();
        }
        return "AWS_TRANSPORT_FAILURE";
    }
}
package com.teampulse.eventtracking.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Set;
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

@Component
@ConditionalOnProperty(name = "teampulse.eventbridge.enabled", havingValue = "true")
public class AwsEventBridgeOutboxPublisher implements OutboxPublisher {
    private static final Set<String> RETRYABLE_EVENT_ERRORS = Set.of(
            "InternalException", "InternalFailure", "RequestLimitExceeded", "ServiceUnavailable", "ThrottlingException");

    private final EventBridgeClient client;
    private final ObjectMapper mapper;
    private final String busName;

    public AwsEventBridgeOutboxPublisher(EventBridgeClient client, ObjectMapper mapper,
                                         @Value("${teampulse.eventbridge.bus-name:default}") String busName) {
        this.client = client;
        this.mapper = mapper;
        this.busName = busName;
    }

    @Override
    public void publish(Message message) {
        final String detail;
        try {
            detail = mapper.writeValueAsString(message.detail());
        } catch (JsonProcessingException e) {
            throw new OutboxPublishException("INVALID_EVENT_DETAIL", false, e);
        }

        try {
            PutEventsResponse response = client.putEvents(PutEventsRequest.builder()
                    .entries(PutEventsRequestEntry.builder()
                            .eventBusName(busName)
                            .source(message.source())
                            .detailType(message.detailType())
                            .detail(detail)
                            .build())
                    .build());
            if (response.failedEntryCount() > 0) {
                PutEventsResultEntry failed = response.entries().stream()
                        .filter(entry -> entry.errorCode() != null)
                        .findFirst().orElse(null);
                String code = failed == null ? "UNKNOWN_EVENTBRIDGE_FAILURE" : failed.errorCode();
                throw new OutboxPublishException(code, retryableEventError(code), null);
            }
        } catch (OutboxPublishException e) {
            throw e;
        } catch (SdkException e) {
            throw new OutboxPublishException(errorCode(e), retryableSdkError(e), e);
        }
    }

    private static boolean retryableSdkError(SdkException failure) {
        if (failure instanceof AwsServiceException service) {
            int status = service.statusCode();
            return status == 429 || status >= 500 || failure.retryable();
        }
        return failure.retryable();
    }

    private static boolean retryableEventError(String code) {
        return RETRYABLE_EVENT_ERRORS.contains(code);
    }

    private static String errorCode(SdkException failure) {
        if (failure instanceof AwsServiceException service && service.awsErrorDetails() != null
                && service.awsErrorDetails().errorCode() != null) {
            return service.awsErrorDetails().errorCode();
        }
        return "AWS_TRANSPORT_FAILURE";
    }
}
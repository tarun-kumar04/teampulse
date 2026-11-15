package com.teampulse.identity.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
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
public class AwsIdentityEventBridgePublisher implements WorkloadOutboxTransport {
    public static final String SOURCE = "com.teampulse.identity";
    private static final Set<String> EVENT_TYPES = Set.of(
            "TeamMembershipChanged.v1", "EmployeeDeactivated.v1");
    private static final Set<String> RETRYABLE_EVENT_ERRORS = Set.of(
            "InternalException", "InternalFailure", "RequestLimitExceeded", "ServiceUnavailable", "ThrottlingException");

    private final EventBridgeClient client;
    private final ObjectMapper mapper;
    private final String busName;

    public AwsIdentityEventBridgePublisher(EventBridgeClient client, ObjectMapper mapper,
                                           @Value("${teampulse.eventbridge.bus-name:default}") String busName) {
        this.client = client;
        this.mapper = mapper;
        this.busName = busName;
    }

    @Override
    public void publish(java.util.UUID eventId, String eventType, String aggregateType, String aggregateId,
                        long aggregateVersion, java.util.UUID correlationId, java.time.Instant occurredAt,
                        JsonNode payload) {
        if (!EVENT_TYPES.contains(eventType)) {
            throw new OutboxPublishException("UNSUPPORTED_EVENT_TYPE", false, null);
        }

        final String detail;
        try {
            detail = mapper.writeValueAsString(payload);
        } catch (JsonProcessingException failure) {
            throw new OutboxPublishException("INVALID_EVENT_DETAIL", false, failure);
        }

        try {
            PutEventsResponse response = client.putEvents(PutEventsRequest.builder()
                    .entries(PutEventsRequestEntry.builder()
                            .eventBusName(busName)
                            .source(SOURCE)
                            .detailType(eventType)
                            .detail(detail)
                            .build())
                    .build());
            if (response.failedEntryCount() != null && response.failedEntryCount() > 0) {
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
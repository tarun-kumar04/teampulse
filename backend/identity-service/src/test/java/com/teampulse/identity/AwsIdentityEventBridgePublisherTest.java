package com.teampulse.identity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.identity.service.AwsIdentityEventBridgePublisher;
import com.teampulse.identity.service.OutboxPublishException;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResponse;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResultEntry;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AwsIdentityEventBridgePublisherTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void publishesOnlyConfirmedIdentityEventsWithOriginalEnvelopeAndPayload() throws Exception {
        EventBridgeClient client = mock(EventBridgeClient.class);
        when(client.putEvents(any(PutEventsRequest.class))).thenReturn(PutEventsResponse.builder()
                .failedEntryCount(0).build());
        AwsIdentityEventBridgePublisher publisher = new AwsIdentityEventBridgePublisher(client, mapper, "team-pulse");
        UUID eventId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        List<String> eventTypes = List.of("TeamMembershipChanged.v1", "EmployeeDeactivated.v1");
        List<JsonNode> payloads = new ArrayList<>();

        for (String eventType : eventTypes) {
            long version = eventType.equals("TeamMembershipChanged.v1") ? 7 : 4;
            String aggregateId = eventType.equals("TeamMembershipChanged.v1")
                ? employeeId + ":" + teamId : employeeId.toString();
            JsonNode payload = eventType.equals("TeamMembershipChanged.v1")
                ? mapper.readTree("""
                {"eventId":"%s","eventVersion":1,"correlationId":"%s",
                 "occurredAt":"2026-11-19T10:00:00Z","aggregateId":"%s",
                 "aggregateVersion":7,"employeeId":"%s","teamId":"%s",
                 "change":"ADDED","membershipVersion":7}
                """.formatted(eventId, correlationId, aggregateId, employeeId, teamId))
                : mapper.readTree("""
                {"eventId":"%s","eventVersion":1,"correlationId":"%s",
                 "occurredAt":"2026-11-19T10:00:00Z","aggregateId":"%s",
                 "aggregateVersion":4,"employeeId":"%s","deactivatedAt":"2026-11-19T10:00:00Z",
                 "membershipVersion":4,"lifecycleGeneration":4}
                """.formatted(eventId, correlationId, aggregateId, employeeId));
            payloads.add(payload);
            publisher.publish(eventId, eventType,
                eventType.equals("TeamMembershipChanged.v1") ? "TEAM_MEMBERSHIP" : "EMPLOYEE",
                aggregateId, version, correlationId, Instant.parse("2026-11-19T10:00:00Z"), payload);
        }

        var requests = org.mockito.ArgumentCaptor.forClass(PutEventsRequest.class);
        verify(client, org.mockito.Mockito.times(2)).putEvents(requests.capture());
        for (int index = 0; index < eventTypes.size(); index++) {
            var entry = requests.getAllValues().get(index).entries().getFirst();
            assertThat(entry.eventBusName()).isEqualTo("team-pulse");
            assertThat(entry.source()).isEqualTo(AwsIdentityEventBridgePublisher.SOURCE);
            assertThat(entry.detailType()).isEqualTo(eventTypes.get(index));
            assertThat(mapper.readTree(entry.detail())).isEqualTo(payloads.get(index));
            assertThat(mapper.readTree(entry.detail()).get("eventId").asText()).isEqualTo(eventId.toString());
            assertThat(mapper.readTree(entry.detail()).get("aggregateVersion").asLong())
                .isEqualTo(index == 0 ? 7L : 4L);
        }
    }

    @Test
    void classifiesRetryableAndNonRetryableEventBridgeEntryFailures() {
        assertEventFailure("ThrottlingException", true);
        assertEventFailure("MalformedDetail", false);
    }

    @Test
    void rejectsUnknownEventTypesWithoutPublishing() {
        EventBridgeClient client = mock(EventBridgeClient.class);
        AwsIdentityEventBridgePublisher publisher = new AwsIdentityEventBridgePublisher(client, mapper, "default");

        assertThatThrownBy(() -> publisher.publish(UUID.randomUUID(), "EmployeeProvisioned.v1", "EMPLOYEE", "id", 1,
                UUID.randomUUID(), Instant.now(), mapper.createObjectNode()))
                .isInstanceOf(OutboxPublishException.class)
                .satisfies(failure -> {
                    OutboxPublishException publishFailure = (OutboxPublishException) failure;
                    assertThat(publishFailure.failureCode()).isEqualTo("UNSUPPORTED_EVENT_TYPE");
                    assertThat(publishFailure.retryable()).isFalse();
                });
        verify(client, never()).putEvents(any(PutEventsRequest.class));
    }

    private void assertEventFailure(String errorCode, boolean retryable) {
        EventBridgeClient client = mock(EventBridgeClient.class);
        when(client.putEvents(any(PutEventsRequest.class))).thenReturn(PutEventsResponse.builder()
                .failedEntryCount(1)
                .entries(PutEventsResultEntry.builder().errorCode(errorCode).build())
                .build());
        AwsIdentityEventBridgePublisher publisher = new AwsIdentityEventBridgePublisher(client, mapper, "default");

        assertThatThrownBy(() -> publisher.publish(UUID.randomUUID(), "EmployeeDeactivated.v1", "EMPLOYEE", "id", 3,
                UUID.randomUUID(), Instant.now(), mapper.createObjectNode()))
                .isInstanceOf(OutboxPublishException.class)
                .satisfies(failure -> {
                    OutboxPublishException publishFailure = (OutboxPublishException) failure;
                    assertThat(publishFailure.failureCode()).isEqualTo(errorCode);
                    assertThat(publishFailure.retryable()).isEqualTo(retryable);
                });
    }
}

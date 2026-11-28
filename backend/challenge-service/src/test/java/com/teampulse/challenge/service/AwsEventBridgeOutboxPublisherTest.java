package com.teampulse.challenge.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResponse;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResultEntry;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AwsEventBridgeOutboxPublisherTest {
    private final EventBridgeClient client = mock(EventBridgeClient.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final AwsEventBridgeOutboxPublisher publisher =
            new AwsEventBridgeOutboxPublisher(client, mapper, "team-pulse-test");
    private OutboxPublisher.Message message;

    @BeforeEach
    void setUp() {
        UUID eventId = UUID.randomUUID();
        ObjectNode detail = mapper.createObjectNode();
        detail.put("eventId", eventId.toString());
        detail.put("eventVersion", 1);
        message = new OutboxPublisher.Message(eventId, "com.teampulse.challenge", "BadgeAwarded.v1", detail);
    }

    @Test
    void sendsNativeEventBridgeFieldsAndPreservesApplicationEventIdInDetail() throws Exception {
        when(client.putEvents(any(PutEventsRequest.class)))
                .thenReturn(PutEventsResponse.builder().failedEntryCount(0).build());

        publisher.publish(message);

        ArgumentCaptor<PutEventsRequest> request = ArgumentCaptor.forClass(PutEventsRequest.class);
        verify(client).putEvents(request.capture());
        var entry = request.getValue().entries().getFirst();
        assertThat(entry.eventBusName()).isEqualTo("team-pulse-test");
        assertThat(entry.source()).isEqualTo("com.teampulse.challenge");
        assertThat(entry.detailType()).isEqualTo("BadgeAwarded.v1");
        assertThat(mapper.readTree(entry.detail()).get("eventId").asText()).isEqualTo(message.eventId().toString());
    }

    @Test
    void classifiesRetryablePartialEventBridgeFailures() {
        when(client.putEvents(any(PutEventsRequest.class))).thenReturn(PutEventsResponse.builder().failedEntryCount(1)
                .entries(PutEventsResultEntry.builder().errorCode("ThrottlingException").build()).build());

        assertThatThrownBy(() -> publisher.publish(message))
                .isInstanceOf(OutboxPublishException.class)
                .satisfies(error -> {
                    OutboxPublishException failure = (OutboxPublishException) error;
                    assertThat(failure.failureCode()).isEqualTo("ThrottlingException");
                    assertThat(failure.retryable()).isTrue();
                });
    }

    @Test
    void classifiesNonRetryablePartialEventBridgeFailures() {
        when(client.putEvents(any(PutEventsRequest.class))).thenReturn(PutEventsResponse.builder().failedEntryCount(1)
                .entries(PutEventsResultEntry.builder().errorCode("MalformedDetail").build()).build());

        assertThatThrownBy(() -> publisher.publish(message))
                .isInstanceOf(OutboxPublishException.class)
                .satisfies(error -> assertThat(((OutboxPublishException) error).retryable()).isFalse());
    }
}
package com.teampulse.eventtracking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.teampulse.eventtracking.service.AwsEventBridgeOutboxPublisher;
import com.teampulse.eventtracking.service.OutboxPublishException;
import com.teampulse.eventtracking.service.OutboxPublisher.Message;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResponse;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResultEntry;

class AwsEventBridgeOutboxPublisherTest {
    private final EventBridgeClient client = org.mockito.Mockito.mock(EventBridgeClient.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final AwsEventBridgeOutboxPublisher publisher = new AwsEventBridgeOutboxPublisher(client, mapper, "team-pulse-test");
    private Message message;

    @BeforeEach
    void setUp() {
        UUID eventId = UUID.randomUUID();
        ObjectNode detail = mapper.createObjectNode();
        detail.put("eventId", eventId.toString());
        detail.put("eventVersion", 1);
        message = new Message(eventId, "com.teampulse.eventtracking", "ActivityCompleted.v1", detail);
    }

    @Test
    void sendsNativeEventBridgeFieldsAndPreservesApplicationEventIdInDetail() throws Exception {
        when(client.putEvents(any(PutEventsRequest.class))).thenReturn(PutEventsResponse.builder().failedEntryCount(0).build());

        publisher.publish(message);

        ArgumentCaptor<PutEventsRequest> request = ArgumentCaptor.forClass(PutEventsRequest.class);
        verify(client).putEvents(request.capture());
        var entry = request.getValue().entries().getFirst();
        assertThat(entry.eventBusName()).isEqualTo("team-pulse-test");
        assertThat(entry.source()).isEqualTo("com.teampulse.eventtracking");
        assertThat(entry.detailType()).isEqualTo("ActivityCompleted.v1");
        assertThat(mapper.readTree(entry.detail()).get("eventId").asText()).isEqualTo(message.eventId().toString());
    }

    @Test
    void treatsRetryablePartialEntryFailureAsUnpublished() {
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
    void classifiesNonRetryablePartialEntryFailure() {
        when(client.putEvents(any(PutEventsRequest.class))).thenReturn(PutEventsResponse.builder().failedEntryCount(1)
                .entries(PutEventsResultEntry.builder().errorCode("MalformedDetail").build()).build());

        assertThatThrownBy(() -> publisher.publish(message))
                .isInstanceOf(OutboxPublishException.class)
                .satisfies(error -> assertThat(((OutboxPublishException) error).retryable()).isFalse());
    }
}
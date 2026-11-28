package com.teampulse.challenge.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.challenge.api.ActivityCompletedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class LocalActivityCompletedSqsAdapterTest {
    private static final String QUEUE_URL = "http://localhost:4566/000000000000/teampulse-challenge";
    private static final String EVENT_ID = "123e4567-e89b-42d3-a456-426614174001";

    @Mock private SqsClient sqs;
    @Mock private ChallengeDomainService challengeDomain;
    private LocalActivityCompletedSqsAdapter adapter;
    private ObjectMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new ObjectMapper().findAndRegisterModules();
        adapter = new LocalActivityCompletedSqsAdapter(sqs, mapper, challengeDomain, QUEUE_URL, 0);
    }

    @Test
    void processesActivityDetailAndAcknowledgesOnlyAfterDomainSuccess() throws Exception {
        Message message = message(envelope(detail(EVENT_ID)));

        adapter.processMessage(message);

        InOrder order = inOrder(challengeDomain, sqs);
        order.verify(challengeDomain).processActivityCompleted(any(ActivityCompletedEvent.class));
        order.verify(sqs).deleteMessage(any(DeleteMessageRequest.class));
        var event = org.mockito.ArgumentCaptor.forClass(ActivityCompletedEvent.class);
        verify(challengeDomain).processActivityCompleted(event.capture());
        org.assertj.core.api.Assertions.assertThat(event.getValue().eventId()).isEqualTo(UUID.fromString(EVENT_ID));
    }

    @Test
    void leavesMalformedEnvelopeUndeleted() {
        adapter.processMessage(message("not-json"));

        verify(challengeDomain, never()).processActivityCompleted(any());
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void leavesUnsupportedEventTypeUndeleted() throws Exception {
        String wrongType = envelope(detail(EVENT_ID)).replace("ActivityCompleted.v1", "StreakUpdated.v1");

        adapter.processMessage(message(wrongType));

        verify(challengeDomain, never()).processActivityCompleted(any());
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void leavesMessageUndeletedWhenDomainProcessingFails() throws Exception {
        doThrow(new IllegalStateException("processing failed"))
            .when(challengeDomain).processActivityCompleted(any(ActivityCompletedEvent.class));

        adapter.processMessage(message(envelope(detail(EVENT_ID))));

        verify(challengeDomain).processActivityCompleted(any(ActivityCompletedEvent.class));
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    private Message message(String body) {
        return Message.builder().messageId("sqs-message-id").receiptHandle("receipt-handle").body(body).build();
    }

    private String envelope(String detail) {
        return """
                {"version":"0","id":"transport-id","detail-type":"ActivityCompleted.v1",
                 "source":"com.teampulse.eventtracking","account":"000000000000",
                 "time":"2026-11-20T12:00:00Z","region":"us-east-1","resources":[],"detail":%s}
                """.formatted(detail);
    }

    private String detail(String eventId) {
        return """
                {"eventId":"%s","eventVersion":1,"correlationId":"123e4567-e89b-42d3-a456-426614174002",
                 "occurredAt":"2026-11-20T12:00:00Z","aggregateId":"123e4567-e89b-42d3-a456-426614174003",
                 "aggregateVersion":1,"completionId":"123e4567-e89b-42d3-a456-426614174003",
                 "employeeId":"123e4567-e89b-42d3-a456-426614174004","activityType":"WALKING",
                 "completionTime":"2026-11-20T12:00:00Z","sharingScope":"PRIVATE"}
                """.formatted(eventId);
    }
}
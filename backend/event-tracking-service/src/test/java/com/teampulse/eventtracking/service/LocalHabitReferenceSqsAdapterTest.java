package com.teampulse.eventtracking.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class LocalHabitReferenceSqsAdapterTest {
    private static final String QUEUE_URL = "http://localhost:4566/000000000000/teampulse-event-tracking";
    private static final UUID HABIT_ID = UUID.fromString("123e4567-e89b-42d3-a456-426614174001");
    private static final UUID OWNER_ID = UUID.fromString("123e4567-e89b-42d3-a456-426614174002");
    private static final UUID EVENT_ID = UUID.fromString("123e4567-e89b-42d3-a456-426614174003");

    @Mock private SqsClient sqs;
    @Mock private HabitReferenceProjector projector;
    private LocalHabitReferenceSqsAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new LocalHabitReferenceSqsAdapter(
                sqs, new ObjectMapper().findAndRegisterModules(), projector, QUEUE_URL, 0);
    }

    @Test
    void dispatchesCreatedAndDeletedEventsAndAcknowledgesAfterHandling() {
        ArgumentCaptor<DeleteMessageRequest> deletes = ArgumentCaptor.forClass(DeleteMessageRequest.class);
        InOrder order = inOrder(projector, sqs);

        adapter.processMessage(message(envelope("HabitCreated.v1", createdDetail()), "created-receipt"));
        order.verify(projector).created(HABIT_ID, OWNER_ID, 1);
        order.verify(sqs).deleteMessage(deletes.capture());

        adapter.processMessage(message(envelope("HabitDeleted.v1", deletedDetail()), "deleted-receipt"));
        order.verify(projector).deleted(HABIT_ID, 2);
        order.verify(sqs).deleteMessage(deletes.capture());

        assertThat(deletes.getAllValues()).extracting(DeleteMessageRequest::queueUrl)
                .containsOnly(QUEUE_URL);
        assertThat(deletes.getAllValues()).extracting(DeleteMessageRequest::receiptHandle)
                .containsExactly("created-receipt", "deleted-receipt");
    }

    @Test
    void leavesMalformedEnvelopeUndeleted() {
        adapter.processMessage(message("not-json", "malformed-receipt"));

        verify(projector, never()).created(any(), any(), anyLong());
        verify(projector, never()).deleted(any(), anyLong());
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void leavesUnsupportedEventTypeUndeleted() {
        adapter.processMessage(message(envelope("NotificationRequested.v1", "{}"), "unsupported-receipt"));

        verify(projector, never()).created(any(), any(), anyLong());
        verify(projector, never()).deleted(any(), anyLong());
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void leavesMessageUndeletedWhenProjectorFails() {
        doThrow(new IllegalStateException("projection failed"))
                .when(projector).deleted(HABIT_ID, 2);

        adapter.processMessage(message(envelope("HabitDeleted.v1", deletedDetail()), "failure-receipt"));

        verify(projector).deleted(HABIT_ID, 2);
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    private static String envelope(String detailType, String detail) {
        return """
                {"version":"0","id":"transport-id","detail-type":"%s","source":"com.teampulse.habit",
                 "account":"000000000000","time":"2026-11-20T12:00:00Z","region":"us-east-1",
                 "resources":[],"detail":%s}
                """.formatted(detailType, detail);
    }

    private static String createdDetail() {
        return """
                {"eventId":"%s","eventVersion":1,"correlationId":"123e4567-e89b-42d3-a456-426614174004",
                 "occurredAt":"2026-11-20T12:00:00Z","aggregateId":"%s","aggregateVersion":1,
                 "habitId":"%s","ownerEmployeeId":"%s","sharingScope":"PRIVATE"}
                """.formatted(EVENT_ID, HABIT_ID, HABIT_ID, OWNER_ID);
    }

    private static String deletedDetail() {
        return """
                {"eventId":"%s","eventVersion":1,"correlationId":"123e4567-e89b-42d3-a456-426614174004",
                 "occurredAt":"2026-11-20T12:00:00Z","aggregateId":"%s","aggregateVersion":2,
                 "habitId":"%s","deletedAt":"2026-11-20T12:00:00Z"}
                """.formatted(EVENT_ID, HABIT_ID, HABIT_ID);
    }

    private static Message message(String body, String receiptHandle) {
        return Message.builder().messageId("message-id").receiptHandle(receiptHandle).body(body).build();
    }
}
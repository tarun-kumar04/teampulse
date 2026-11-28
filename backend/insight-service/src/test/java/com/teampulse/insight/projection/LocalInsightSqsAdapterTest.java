package com.teampulse.insight.projection;

import com.fasterxml.jackson.databind.JsonNode;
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

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LocalInsightSqsAdapterTest {
    private static final String QUEUE_URL = "http://localhost:4566/000000000000/teampulse-insight";
    private static final List<EventRoute> ROUTES = List.of(
            new EventRoute("com.teampulse.eventtracking", "ActivityCompleted.v1"),
            new EventRoute("com.teampulse.eventtracking", "StreakUpdated.v1"),
            new EventRoute("com.teampulse.challenge", "ChallengeJoined.v1"),
            new EventRoute("com.teampulse.challenge", "ChallengeProgressUpdated.v1"),
            new EventRoute("com.teampulse.challenge", "BadgeAwarded.v1"),
            new EventRoute("com.teampulse.habit", "HabitCreated.v1"),
            new EventRoute("com.teampulse.habit", "HabitSharingChanged.v1"),
            new EventRoute("com.teampulse.habit", "HabitDeleted.v1"));

    @Mock private SqsClient sqs;
    @Mock private InsightEventProjector projector;
    private ObjectMapper mapper;
    private LocalInsightSqsAdapter adapter;

    @BeforeEach
    void setUp() {
        mapper = new ObjectMapper().findAndRegisterModules();
        adapter = new LocalInsightSqsAdapter(sqs, mapper, projector, QUEUE_URL, 0);
    }

    @Test
    void dispatchesEverySupportedTypeAndAcknowledgesAfterProjection() throws Exception {
        when(projector.process(any(InsightEvent.class))).thenReturn(ApplyResult.APPLIED);
        ArgumentCaptor<InsightEvent> eventCaptor = ArgumentCaptor.forClass(InsightEvent.class);
        ArgumentCaptor<DeleteMessageRequest> deleteCaptor = ArgumentCaptor.forClass(DeleteMessageRequest.class);
        InOrder order = inOrder(projector, sqs);

        for (int i = 0; i < ROUTES.size(); i++) {
            EventRoute route = ROUTES.get(i);
            String eventId = UUID.nameUUIDFromBytes(route.detailType().getBytes()).toString();
            String detailJson = "{\"eventId\":\"" + eventId + "\",\"eventVersion\":1,\"marker\":\"original\"}";
            adapter.processMessage(message(envelope(route, detailJson), "receipt-" + i));
            order.verify(projector).process(eventCaptor.capture());
            order.verify(sqs).deleteMessage(deleteCaptor.capture());
        }

        for (int i = 0; i < ROUTES.size(); i++) {
            InsightEvent received = eventCaptor.getAllValues().get(i);
            EventRoute expected = ROUTES.get(i);
            JsonNode expectedDetail = mapper.readTree("{\"eventId\":\""
                    + UUID.nameUUIDFromBytes(expected.detailType().getBytes())
                    + "\",\"eventVersion\":1,\"marker\":\"original\"}");
            assertThat(received.source()).isEqualTo(expected.source());
            assertThat(received.detailType()).isEqualTo(expected.detailType());
            assertThat(received.detail()).isEqualTo(expectedDetail);
            assertThat(received.detail().path("eventId").asText()).isEqualTo(expectedDetail.path("eventId").asText());
            assertThat(deleteCaptor.getAllValues().get(i).queueUrl()).isEqualTo(QUEUE_URL);
            assertThat(deleteCaptor.getAllValues().get(i).receiptHandle()).isEqualTo("receipt-" + i);
        }
    }

    @Test
    void leavesMalformedEnvelopeUndeleted() {
        adapter.processMessage(message("not-json", "receipt-malformed"));

        verify(projector, never()).process(any());
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void leavesUnsupportedEventTypeUndeleted() {
        adapter.processMessage(message(envelope(
                new EventRoute("com.teampulse.notification", "NotificationRequested.v1"), "{}"), "receipt-unsupported"));

        verify(projector, never()).process(any());
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void leavesMessageUndeletedWhenProjectionFails() {
        doThrow(new IllegalStateException("projection failed"))
                .when(projector).process(any(InsightEvent.class));

        adapter.processMessage(message(envelope(ROUTES.getFirst(), "{\"eventId\":\"123e4567-e89b-42d3-a456-426614174001\"}"),
                "receipt-failure"));

        verify(projector).process(any(InsightEvent.class));
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    private String envelope(EventRoute route, String detail) {
        return """
                {"version":"0","id":"transport-id","detail-type":"%s","source":"%s",
                 "account":"000000000000","time":"2026-11-20T12:00:00Z","region":"us-east-1",
                 "resources":[],"detail":%s}
                """.formatted(route.detailType(), route.source(), detail);
    }

    private Message message(String body, String receiptHandle) {
        return Message.builder().messageId("message-id").receiptHandle(receiptHandle).body(body).build();
    }

    private record EventRoute(String source, String detailType) { }
}
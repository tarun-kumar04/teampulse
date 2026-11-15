package com.teampulse.habit.service;

import com.teampulse.habit.domain.EmployeeDeactivatedEvent;
import com.teampulse.habit.domain.TeamMembershipChangedEvent;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class LocalIdentityLifecycleSqsAdapterTest {
    private static final String QUEUE_URL = "http://localhost:4566/000000000000/teampulse-habit";
    private static final UUID EVENT_ID = UUID.fromString("123e4567-e89b-42d3-a456-426614174001");
    private static final UUID CORRELATION_ID = UUID.fromString("123e4567-e89b-42d3-a456-426614174002");
    private static final UUID EMPLOYEE_ID = UUID.fromString("123e4567-e89b-42d3-a456-426614174003");
    private static final UUID TEAM_ID = UUID.fromString("123e4567-e89b-42d3-a456-426614174004");

    @Mock private SqsClient sqs;
    @Mock private IdentityLifecycleEventHandler handler;
    private LocalIdentityLifecycleSqsAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new LocalIdentityLifecycleSqsAdapter(
                sqs, new ObjectMapper().findAndRegisterModules(), handler, QUEUE_URL, 0);
    }

    @Test
    void dispatchesBothIdentityEventsPreservingIdsAndVersionsBeforeAcknowledgement() {
        ArgumentCaptor<TeamMembershipChangedEvent> membershipEvents =
                ArgumentCaptor.forClass(TeamMembershipChangedEvent.class);
        ArgumentCaptor<EmployeeDeactivatedEvent> deactivationEvents =
                ArgumentCaptor.forClass(EmployeeDeactivatedEvent.class);
        ArgumentCaptor<DeleteMessageRequest> deletes = ArgumentCaptor.forClass(DeleteMessageRequest.class);
        InOrder order = inOrder(handler, sqs);

        adapter.processMessage(message(envelope("TeamMembershipChanged.v1", membershipDetail()), "membership-receipt"));
        order.verify(handler).handle(membershipEvents.capture());
        order.verify(sqs).deleteMessage(deletes.capture());

        adapter.processMessage(message(envelope("EmployeeDeactivated.v1", deactivatedDetail()), "deactivation-receipt"));
        order.verify(handler).handle(deactivationEvents.capture());
        order.verify(sqs).deleteMessage(deletes.capture());

        TeamMembershipChangedEvent membership = membershipEvents.getValue();
        assertThat(membership.eventId()).isEqualTo(EVENT_ID);
        assertThat(membership.correlationId()).isEqualTo(CORRELATION_ID);
        assertThat(membership.employeeId()).isEqualTo(EMPLOYEE_ID);
        assertThat(membership.teamId()).isEqualTo(TEAM_ID);
        assertThat(membership.change()).isEqualTo(TeamMembershipChangedEvent.Change.REMOVED);
        assertThat(membership.membershipVersion()).isEqualTo(9L);

        EmployeeDeactivatedEvent deactivated = deactivationEvents.getValue();
        assertThat(deactivated.eventId()).isEqualTo(EVENT_ID);
        assertThat(deactivated.correlationId()).isEqualTo(CORRELATION_ID);
        assertThat(deactivated.employeeId()).isEqualTo(EMPLOYEE_ID);
        assertThat(deactivated.lifecycleGeneration()).isEqualTo(2L);
        assertThat(deactivated.deactivatedAt().toString()).isEqualTo("2026-11-20T12:00:00Z");

        assertThat(deletes.getAllValues()).extracting(DeleteMessageRequest::queueUrl).containsOnly(QUEUE_URL);
        assertThat(deletes.getAllValues()).extracting(DeleteMessageRequest::receiptHandle)
                .containsExactly("membership-receipt", "deactivation-receipt");
    }

    @Test
    void leavesMalformedEnvelopeUndeleted() {
        adapter.processMessage(message("not-json", "malformed-receipt"));

        verify(handler, never()).handle(any(TeamMembershipChangedEvent.class));
        verify(handler, never()).handle(any(EmployeeDeactivatedEvent.class));
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void leavesUnsupportedEventUndeleted() {
        adapter.processMessage(message(envelope("NotificationRequested.v1", "{}"), "unsupported-receipt"));

        verify(handler, never()).handle(any(TeamMembershipChangedEvent.class));
        verify(handler, never()).handle(any(EmployeeDeactivatedEvent.class));
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void rejectsMismatchedVersionsWithoutAcknowledging() {
        String badMembership = membershipDetail().replace("\"aggregateVersion\":9", "\"aggregateVersion\":8");
        adapter.processMessage(message(envelope("TeamMembershipChanged.v1", badMembership), "bad-membership"));
        String badGenerationAlias = deactivatedDetail().replace("\"membershipVersion\":2", "\"membershipVersion\":1");
        adapter.processMessage(message(envelope("EmployeeDeactivated.v1", badGenerationAlias), "bad-generation"));

        verify(handler, never()).handle(any(TeamMembershipChangedEvent.class));
        verify(handler, never()).handle(any(EmployeeDeactivatedEvent.class));
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void leavesMessageUndeletedWhenLifecycleHandlerFails() {
        doThrow(new IllegalStateException("handler failed"))
                .when(handler).handle(any(EmployeeDeactivatedEvent.class));

        adapter.processMessage(message(envelope("EmployeeDeactivated.v1", deactivatedDetail()), "failure-receipt"));

        verify(handler).handle(any(EmployeeDeactivatedEvent.class));
        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    private static String envelope(String detailType, String detail) {
        return """
                {"version":"0","id":"transport-id","detail-type":"%s","source":"com.teampulse.identity",
                 "account":"000000000000","time":"2026-11-20T12:00:00Z","region":"us-east-1",
                 "resources":[],"detail":%s}
                """.formatted(detailType, detail);
    }

    private static String membershipDetail() {
        return """
                {"eventId":"%s","eventVersion":1,"correlationId":"%s","occurredAt":"2026-11-20T12:00:00Z",
                 "aggregateId":"%s:%s","aggregateVersion":9,"employeeId":"%s","teamId":"%s",
                 "change":"REMOVED","membershipVersion":9}
                """.formatted(EVENT_ID, CORRELATION_ID, EMPLOYEE_ID, TEAM_ID, EMPLOYEE_ID, TEAM_ID);
    }

    private static String deactivatedDetail() {
        return """
                {"eventId":"%s","eventVersion":1,"correlationId":"%s","occurredAt":"2026-11-20T12:00:00Z",
                 "aggregateId":"%s","aggregateVersion":2,"employeeId":"%s",
                 "deactivatedAt":"2026-11-20T12:00:00Z","membershipVersion":2,"lifecycleGeneration":2}
                """.formatted(EVENT_ID, CORRELATION_ID, EMPLOYEE_ID, EMPLOYEE_ID);
    }

    private static Message message(String body, String receiptHandle) {
        return Message.builder().messageId("message-id").receiptHandle(receiptHandle).body(body).build();
    }
}
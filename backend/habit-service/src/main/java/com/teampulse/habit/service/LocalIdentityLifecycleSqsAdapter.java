package com.teampulse.habit.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.habit.domain.EmployeeDeactivatedEvent;
import com.teampulse.habit.domain.TeamMembershipChangedEvent;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

@Component
@Profile("local")
@ConditionalOnProperty(name = "teampulse.local.sqs.enabled", havingValue = "true")
public class LocalIdentityLifecycleSqsAdapter {
    private static final Logger LOGGER = LoggerFactory.getLogger(LocalIdentityLifecycleSqsAdapter.class);
    private static final String SOURCE = "com.teampulse.identity";
    private static final String TEAM_MEMBERSHIP_CHANGED = "TeamMembershipChanged.v1";
    private static final String EMPLOYEE_DEACTIVATED = "EmployeeDeactivated.v1";
    private static final int MAX_MESSAGES = 10;

    private final SqsClient sqs;
    private final ObjectMapper mapper;
    private final IdentityLifecycleEventHandler handler;
    private final String queueUrl;
    private final int waitTimeSeconds;

    public LocalIdentityLifecycleSqsAdapter(
            SqsClient sqs,
            ObjectMapper mapper,
            IdentityLifecycleEventHandler handler,
            @Value("${teampulse.local.sqs.queue-url:http://localhost:4566/000000000000/teampulse-habit}") String queueUrl,
            @Value("${teampulse.local.sqs.wait-time-seconds:5}") int waitTimeSeconds) {
        this.sqs = sqs;
        this.mapper = mapper;
        this.handler = handler;
        this.queueUrl = queueUrl;
        this.waitTimeSeconds = Math.max(0, Math.min(20, waitTimeSeconds));
    }

    @Scheduled(fixedDelayString = "${teampulse.local.sqs.poll-interval-ms:1000}")
    public void poll() {
        List<Message> messages = sqs.receiveMessage(ReceiveMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .maxNumberOfMessages(MAX_MESSAGES)
                        .waitTimeSeconds(waitTimeSeconds)
                        .build())
                .messages();
        for (Message message : messages) {
            processMessage(message);
        }
    }

    void processMessage(Message message) {
        String eventId = "unknown";
        try {
            ParsedEvent event = parseEvent(message.body());
            eventId = event.eventId().toString();
            dispatch(event);
            sqs.deleteMessage(DeleteMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .receiptHandle(message.receiptHandle())
                    .build());
        } catch (RuntimeException | JsonProcessingException failure) {
            // Leave failed/malformed messages undeleted so SQS redelivery and the queue's DLQ policy apply.
            LOGGER.warn("Habit Identity SQS message not acknowledged: eventId={}, messageId={}, errorType={}",
                    eventId, message.messageId(), failure.getClass().getSimpleName());
        }
    }

    private ParsedEvent parseEvent(String body) throws JsonProcessingException {
        JsonNode envelope = mapper.readTree(body);
        if (envelope == null || !envelope.isObject()) {
            throw new IllegalArgumentException("EventBridge envelope must be an object.");
        }
        String source = text(envelope, "source");
        String detailType = text(envelope, "detail-type");
        if (!SOURCE.equals(source)
                || !(TEAM_MEMBERSHIP_CHANGED.equals(detailType) || EMPLOYEE_DEACTIVATED.equals(detailType))) {
            throw new IllegalArgumentException("Unsupported EventBridge source/detail-type.");
        }
        text(envelope, "id");
        Instant.parse(text(envelope, "time"));
        JsonNode detail = envelope.get("detail");
        if (detail == null || !detail.isObject()) {
            throw new IllegalArgumentException("EventBridge detail must be an object.");
        }
        UUID eventId = uuid(detail, "eventId");
        if (!detail.path("eventVersion").isIntegralNumber() || detail.path("eventVersion").asInt(-1) != 1) {
            throw new IllegalArgumentException("Unsupported event version.");
        }
        UUID correlationId = uuid(detail, "correlationId");
        Instant.parse(text(detail, "occurredAt"));
        return new ParsedEvent(eventId, correlationId, detailType, detail);
    }

    private void dispatch(ParsedEvent event) {
        JsonNode detail = event.detail();
        UUID employeeId = uuid(detail, "employeeId");
        long aggregateVersion = positiveLong(detail, "aggregateVersion");
        String aggregateId = text(detail, "aggregateId");

        if (TEAM_MEMBERSHIP_CHANGED.equals(event.detailType())) {
            UUID teamId = uuid(detail, "teamId");
            long membershipVersion = positiveLong(detail, "membershipVersion");
            if (!aggregateId.equals(employeeId + ":" + teamId) || aggregateVersion != membershipVersion) {
                throw new IllegalArgumentException("Invalid team membership event version or aggregate.");
            }
            TeamMembershipChangedEvent.Change change = TeamMembershipChangedEvent.Change.valueOf(
                    text(detail, "change"));
            handler.handle(new TeamMembershipChangedEvent(event.eventId(), event.correlationId(), employeeId,
                    teamId, change, membershipVersion));
            return;
        }

        long lifecycleGeneration = positiveLong(detail, "lifecycleGeneration");
        if (!aggregateId.equals(employeeId.toString()) || aggregateVersion != lifecycleGeneration) {
            throw new IllegalArgumentException("Invalid employee lifecycle generation or aggregate.");
        }
        JsonNode membershipVersion = detail.get("membershipVersion");
        if (membershipVersion != null && (!membershipVersion.isIntegralNumber()
                || !membershipVersion.canConvertToLong() || membershipVersion.asLong() != lifecycleGeneration)) {
            throw new IllegalArgumentException("Employee lifecycle compatibility version does not match generation.");
        }
        Instant deactivatedAt = Instant.parse(text(detail, "deactivatedAt"));
        handler.handle(new EmployeeDeactivatedEvent(event.eventId(), event.correlationId(), employeeId,
                deactivatedAt, lifecycleGeneration));
    }

    private static UUID uuid(JsonNode node, String field) {
        String value = text(node, field);
        UUID parsed = UUID.fromString(value);
        if (!parsed.toString().equalsIgnoreCase(value)) {
            throw new IllegalArgumentException("Invalid UUID in Identity event.");
        }
        return parsed;
    }

    private static long positiveLong(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() <= 0) {
            throw new IllegalArgumentException("Invalid positive Identity event version.");
        }
        return value.asLong();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing Identity event field.");
        }
        return value.asText();
    }

    private record ParsedEvent(UUID eventId, UUID correlationId, String detailType, JsonNode detail) { }
}
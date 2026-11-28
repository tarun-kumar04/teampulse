package com.teampulse.eventtracking.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Set;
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
public class LocalHabitReferenceSqsAdapter {
    private static final Logger LOGGER = LoggerFactory.getLogger(LocalHabitReferenceSqsAdapter.class);
    private static final String EXPECTED_SOURCE = "com.teampulse.habit";
    private static final String HABIT_CREATED = "HabitCreated.v1";
    private static final String HABIT_DELETED = "HabitDeleted.v1";
    private static final Set<String> SUPPORTED_TYPES = Set.of(HABIT_CREATED, HABIT_DELETED);
    private static final int MAX_MESSAGES = 10;

    private final SqsClient sqs;
    private final ObjectMapper mapper;
    private final HabitReferenceProjector projector;
    private final String queueUrl;
    private final int waitTimeSeconds;

    public LocalHabitReferenceSqsAdapter(
            SqsClient sqs,
            ObjectMapper mapper,
            HabitReferenceProjector projector,
            @Value("${teampulse.local.sqs.queue-url:http://localhost:4566/000000000000/teampulse-event-tracking}") String queueUrl,
            @Value("${teampulse.local.sqs.wait-time-seconds:5}") int waitTimeSeconds) {
        this.sqs = sqs;
        this.mapper = mapper;
        this.projector = projector;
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
            LOGGER.warn("Event Tracking Habit SQS message not acknowledged: eventId={}, messageId={}, errorType={}",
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
        if (!EXPECTED_SOURCE.equals(source) || !SUPPORTED_TYPES.contains(detailType)) {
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
        uuid(detail, "correlationId");
        Instant.parse(text(detail, "occurredAt"));
        return new ParsedEvent(eventId, detailType, detail);
    }

    private void dispatch(ParsedEvent event) {
        JsonNode detail = event.detail();
        UUID habitId = uuid(detail, "habitId");
        long aggregateVersion = positiveLong(detail, "aggregateVersion");
        if (!habitId.toString().equals(text(detail, "aggregateId"))) {
            throw new IllegalArgumentException("Habit aggregate ID does not match the detail.");
        }
        if (HABIT_CREATED.equals(event.detailType())) {
            if (!"PRIVATE".equals(text(detail, "sharingScope")) || aggregateVersion != 1) {
                throw new IllegalArgumentException("Invalid HabitCreated.v1 detail.");
            }
            projector.created(habitId, uuid(detail, "ownerEmployeeId"), aggregateVersion);
        } else {
            Instant.parse(text(detail, "deletedAt"));
            projector.deleted(habitId, aggregateVersion);
        }
    }

    private static UUID uuid(JsonNode node, String field) {
        String value = text(node, field);
        UUID parsed = UUID.fromString(value);
        if (!parsed.toString().equalsIgnoreCase(value)) {
            throw new IllegalArgumentException("Invalid UUID in event detail.");
        }
        return parsed;
    }

    private static long positiveLong(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() < 1) {
            throw new IllegalArgumentException("Invalid aggregate version.");
        }
        return value.asLong();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing event field.");
        }
        return value.asText();
    }

    private record ParsedEvent(UUID eventId, String detailType, JsonNode detail) { }
}
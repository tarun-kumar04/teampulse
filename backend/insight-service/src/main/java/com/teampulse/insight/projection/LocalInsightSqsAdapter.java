package com.teampulse.insight.projection;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Component
@Profile("local")
@ConditionalOnProperty(name = "teampulse.local.sqs.enabled", havingValue = "true")
public class LocalInsightSqsAdapter {
    private static final Logger LOGGER = LoggerFactory.getLogger(LocalInsightSqsAdapter.class);
    private static final int MAX_MESSAGES = 10;
    private static final Map<String, String> SUPPORTED_SOURCES = Map.ofEntries(
            Map.entry("ActivityCompleted.v1", "com.teampulse.eventtracking"),
            Map.entry("StreakUpdated.v1", "com.teampulse.eventtracking"),
            Map.entry("ChallengeJoined.v1", "com.teampulse.challenge"),
            Map.entry("ChallengeProgressUpdated.v1", "com.teampulse.challenge"),
            Map.entry("BadgeAwarded.v1", "com.teampulse.challenge"),
            Map.entry("HabitCreated.v1", "com.teampulse.habit"),
            Map.entry("HabitSharingChanged.v1", "com.teampulse.habit"),
            Map.entry("HabitDeleted.v1", "com.teampulse.habit"));

    private final SqsClient sqs;
    private final ObjectMapper mapper;
    private final InsightEventProjector projector;
    private final String queueUrl;
    private final int waitTimeSeconds;

    public LocalInsightSqsAdapter(
            SqsClient sqs,
            ObjectMapper mapper,
            InsightEventProjector projector,
            @Value("${teampulse.local.sqs.queue-url:http://localhost:4566/000000000000/teampulse-insight}") String queueUrl,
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
        try {
            InsightEvent event = parseEvent(message.body());
            projector.process(event);
            sqs.deleteMessage(DeleteMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .receiptHandle(message.receiptHandle())
                    .build());
        } catch (RuntimeException | JsonProcessingException failure) {
            // Leave failed/malformed messages undeleted so SQS redelivery and the queue's DLQ policy apply.
            LOGGER.warn("Insight SQS message not acknowledged: messageId={}, errorType={}",
                    message.messageId(), failure.getClass().getSimpleName());
        }
    }

    private InsightEvent parseEvent(String body) throws JsonProcessingException {
        JsonNode envelope = mapper.readTree(body);
        if (envelope == null || !envelope.isObject()) {
            throw new IllegalArgumentException("EventBridge envelope must be an object.");
        }
        String source = text(envelope, "source");
        String detailType = text(envelope, "detail-type");
        if (!source.equals(SUPPORTED_SOURCES.get(detailType))) {
            throw new IllegalArgumentException("Unsupported EventBridge source/detail-type.");
        }
        text(envelope, "id");
        Instant.parse(text(envelope, "time"));
        JsonNode detail = envelope.get("detail");
        if (detail == null || !detail.isObject()) {
            throw new IllegalArgumentException("EventBridge detail must be an object.");
        }
        return new InsightEvent(source, detailType, detail);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing EventBridge envelope field.");
        }
        return value.asText();
    }
}
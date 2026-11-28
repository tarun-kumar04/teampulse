package com.teampulse.challenge.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.challenge.api.ActivityCompletedEvent;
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

@Component
@Profile("local")
@ConditionalOnProperty(name = "teampulse.local.sqs.enabled", havingValue = "true")
public class LocalActivityCompletedSqsAdapter {
    private static final Logger LOGGER = LoggerFactory.getLogger(LocalActivityCompletedSqsAdapter.class);
    private static final String EXPECTED_SOURCE = "com.teampulse.eventtracking";
    private static final String EXPECTED_DETAIL_TYPE = "ActivityCompleted.v1";
    private static final int MAX_MESSAGES = 10;

    private final SqsClient sqs;
    private final ObjectMapper mapper;
    private final ChallengeDomainService challengeDomain;
    private final String queueUrl;
    private final int waitTimeSeconds;

    public LocalActivityCompletedSqsAdapter(
            SqsClient sqs,
            ObjectMapper mapper,
            ChallengeDomainService challengeDomain,
            @Value("${teampulse.local.sqs.queue-url:http://localhost:4566/000000000000/teampulse-challenge}") String queueUrl,
            @Value("${teampulse.local.sqs.wait-time-seconds:5}") int waitTimeSeconds) {
        this.sqs = sqs;
        this.mapper = mapper;
        this.challengeDomain = challengeDomain;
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
            JsonNode detail = parseDetail(message.body());
            ActivityCompletedEvent event = mapper.treeToValue(detail, ActivityCompletedEvent.class);
            challengeDomain.processActivityCompleted(event);
            sqs.deleteMessage(DeleteMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .receiptHandle(message.receiptHandle())
                    .build());
        } catch (RuntimeException | JsonProcessingException failure) {
            // Leave failed/malformed messages undeleted so SQS redelivery and the queue's DLQ policy apply.
            LOGGER.warn("Challenge ActivityCompleted SQS message not acknowledged: messageId={}, errorType={}",
                    message.messageId(), failure.getClass().getSimpleName());
        }
    }

    private JsonNode parseDetail(String body) throws JsonProcessingException {
        JsonNode envelope = mapper.readTree(body);
        if (envelope == null || !envelope.isObject()
                || !EXPECTED_SOURCE.equals(text(envelope, "source"))
                || !EXPECTED_DETAIL_TYPE.equals(text(envelope, "detail-type"))) {
            throw new IllegalArgumentException("Unsupported EventBridge envelope.");
        }
        text(envelope, "id");
        Instant.parse(text(envelope, "time"));
        JsonNode detail = envelope.get("detail");
        if (detail == null || !detail.isObject()) {
            throw new IllegalArgumentException("EventBridge detail must be an object.");
        }
        return detail;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing EventBridge envelope field.");
        }
        return value.asText();
    }
}
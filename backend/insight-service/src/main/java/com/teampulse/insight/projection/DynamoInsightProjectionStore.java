package com.teampulse.insight.projection;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
@Profile("!test")
public class DynamoInsightProjectionStore implements InsightProjectionStore {
    private final DynamoDbClient client;
    private final ObjectMapper mapper;
    private final String table;

    public DynamoInsightProjectionStore(DynamoDbClient client, ObjectMapper mapper,
                                        @Value("${teampulse.insight.dynamodb.table-name}") String table) {
        this.client = client;
        this.mapper = mapper;
        this.table = table;
    }

    @Override
    public ApplyResult apply(UUID eventId, List<ProjectionItem> updates) {
        List<TransactWriteItem> actions = new ArrayList<>();
        Map<String, AttributeValue> marker = key("EVENT#" + eventId, "MARKER");
        marker.put("entityType", s("PROCESSED_EVENT"));
        actions.add(TransactWriteItem.builder().put(Put.builder().tableName(table).item(marker)
                .conditionExpression("attribute_not_exists(PK)").build()).build());
        for (ProjectionItem update : updates) {
            Map<String, AttributeValue> attributes = key(update.partitionKey(), update.sortKey());
            attributes.put("entityType", s(update.payload().path("kind").asText("PROJECTION")));
            attributes.put("aggregateVersion", n(update.aggregateVersion()));
            attributes.put("terminal", AttributeValue.builder().bool(update.terminal()).build());
            try {
                attributes.put("payload", s(mapper.writeValueAsString(update.payload())));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Could not serialize insight projection.", e);
            }
            Put.Builder put = Put.builder().tableName(table).item(attributes);
            if (update.versioned()) {
                put.conditionExpression("(attribute_not_exists(aggregateVersion) OR aggregateVersion < :version) "
                        + "AND (attribute_not_exists(terminal) OR terminal = :false)")
                    .expressionAttributeValues(Map.of(":version", n(update.aggregateVersion()),
                        ":false", AttributeValue.builder().bool(false).build()));
            } else {
                put.conditionExpression("attribute_not_exists(PK)");
            }
            actions.add(TransactWriteItem.builder().put(put.build()).build());
        }
        try {
            client.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(actions).build());
            return ApplyResult.APPLIED;
        } catch (TransactionCanceledException conflict) {
            if (client.getItem(GetItemRequest.builder().tableName(table).key(key("EVENT#" + eventId, "MARKER"))
                    .consistentRead(true).build()).hasItem()) return ApplyResult.DUPLICATE;
            return ApplyResult.STALE;
        }
    }


    @Override
    public List<JsonNode> findByPartition(String partitionKey, String sortPrefix) {
        List<JsonNode> result = new ArrayList<>();
        Map<String, AttributeValue> lastKey = Map.of();

        do {
            QueryRequest.Builder query = QueryRequest.builder()
                    .tableName(table)
                    .consistentRead(true);

            if (sortPrefix == null || sortPrefix.isEmpty()) {
                query.keyConditionExpression("PK = :pk")
                        .expressionAttributeValues(
                                Map.of(":pk", s(partitionKey))
                        );
            } else {
                query.keyConditionExpression(
                        "PK = :pk AND begins_with(SK, :prefix)"
                ).expressionAttributeValues(
                        Map.of(
                                ":pk", s(partitionKey),
                                ":prefix", s(sortPrefix)
                        )
                );
            }

            if (!lastKey.isEmpty()) {
                query.exclusiveStartKey(lastKey);
            }

            var page = client.query(query.build());

            for (Map<String, AttributeValue> row : page.items()) {
                try {
                    result.add(mapper.readTree(row.get("payload").s()));
                } catch (JsonProcessingException e) {
                    throw new IllegalStateException(
                            "Stored insight projection is invalid.", e
                    );
                }
            }

            lastKey = page.lastEvaluatedKey();

        } while (lastKey != null && !lastKey.isEmpty());

        return result;
    }


    private static Map<String, AttributeValue> key(String pk, String sk) {
        Map<String, AttributeValue> key = new HashMap<>();
        key.put("PK", s(pk)); key.put("SK", s(sk));
        return key;
    }
    private static AttributeValue s(String value) { return AttributeValue.builder().s(value).build(); }
    private static AttributeValue n(long value) { return AttributeValue.builder().n(Long.toString(value)).build(); }
}

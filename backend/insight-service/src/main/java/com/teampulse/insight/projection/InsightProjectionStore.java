package com.teampulse.insight.projection;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.UUID;

public interface InsightProjectionStore {
    ApplyResult apply(UUID eventId, List<ProjectionItem> items);
    List<JsonNode> findByPartition(String partitionKey, String sortPrefix);
}

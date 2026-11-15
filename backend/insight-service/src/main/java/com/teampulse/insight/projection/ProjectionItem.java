package com.teampulse.insight.projection;

import com.fasterxml.jackson.databind.JsonNode;

public record ProjectionItem(String partitionKey, String sortKey, long aggregateVersion,
                             boolean versioned, boolean terminal, JsonNode payload) { }

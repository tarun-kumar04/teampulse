package com.teampulse.insight.projection;

import com.fasterxml.jackson.databind.JsonNode;

public record InsightEvent(String source, String detailType, JsonNode detail) { }

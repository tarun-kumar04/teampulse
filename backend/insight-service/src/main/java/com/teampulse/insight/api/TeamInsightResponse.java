package com.teampulse.insight.api;

import java.time.Instant;
import java.util.Map;

public record TeamInsightResponse(Instant periodStart, Instant periodEnd, boolean suppressed,
                                  Integer participantCount, Map<String, Double> metrics) { }

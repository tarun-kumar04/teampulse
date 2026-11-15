package com.teampulse.insight.projection;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Repository
@Profile("test")
public class InMemoryInsightProjectionStore implements InsightProjectionStore {
    private final Map<String, ProjectionItem> items = new HashMap<>();
    private final Set<UUID> processedEvents = new HashSet<>();

    @Override
    public synchronized ApplyResult apply(UUID eventId, List<ProjectionItem> updates) {
        if (processedEvents.contains(eventId)) return ApplyResult.DUPLICATE;
        for (ProjectionItem update : updates) {
            ProjectionItem existing = items.get(key(update));
            if (existing != null && (!update.versioned() || existing.aggregateVersion() >= update.aggregateVersion()
                    || existing.terminal())) return ApplyResult.STALE;
        }
        updates.forEach(update -> items.put(key(update), update));
        processedEvents.add(eventId);
        return ApplyResult.APPLIED;
    }

    @Override
    public synchronized List<JsonNode> findByPartition(String partitionKey, String sortPrefix) {
        return items.values().stream().filter(item -> item.partitionKey().equals(partitionKey)
                        && item.sortKey().startsWith(sortPrefix))
                .sorted((a, b) -> a.sortKey().compareTo(b.sortKey()))
                .<JsonNode>map(item -> item.payload().deepCopy()).toList();
    }

    private static String key(ProjectionItem item) { return item.partitionKey() + "\u0000" + item.sortKey(); }
}

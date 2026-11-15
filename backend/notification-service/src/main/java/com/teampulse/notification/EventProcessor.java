package com.teampulse.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service-owned Java entry point. The caller must authenticate the event transport. */
@Service
public class EventProcessor {
    private static final Set<String> REQUEST = Set.of("notificationRequestId", "recipientType", "recipientId", "templateKey", "sourceEventId", "requestReason", "templateVariables");
    private final JdbcTemplate db;
    private final ObjectMapper mapper;
    private final boolean localDelivery;

    public EventProcessor(JdbcTemplate db, ObjectMapper mapper, Environment env, @Value("${teampulse.notification.local-delivery:false}") boolean enabled) {
        this.db = db; this.mapper = mapper;
        if (enabled && (!env.acceptsProfiles(Profiles.of("local", "test")) || env.acceptsProfiles(Profiles.of("prod", "production", "staging"))))
            throw new IllegalStateException("Local delivery is forbidden outside local/test");
        this.localDelivery = enabled;
    }

    public enum Result { ACCEPTED, SUPPRESSED, STALE, DUPLICATE }
    public static class InvalidEvent extends RuntimeException { public InvalidEvent() { super("Invalid or unsupported event"); } }
    public static class EventConflict extends RuntimeException { public EventConflict() { super("Event identity or aggregate conflict"); } }
    public static class DeliveryUnavailable extends RuntimeException { public DeliveryUnavailable() { super("Notification processing unavailable; retry later"); } }
    record Validated(String source, String type, UUID eventId, String aggregateId, long version, JsonNode detail, String eventHash) { }

    @Transactional
    public Result process(JsonNode envelope) {
        Validated event = validate(envelope);
        // Do not commit any identity or cursor until delivery and recipient policy are available.
        if (!localDelivery || event.detail().path("recipientType").asText().equals("TEAM"))
            throw new DeliveryUnavailable();
        int inserted = db.update("INSERT INTO processed_event(event_id,payload_hash) VALUES (?,?) ON CONFLICT DO NOTHING", event.eventId(), event.eventHash());
        if (inserted == 0) {
            String previous = db.queryForObject("SELECT payload_hash FROM processed_event WHERE event_id=?", String.class, event.eventId());
            if (!event.eventHash().equals(previous)) throw new EventConflict();
            return Result.DUPLICATE;
        }
        db.update("INSERT INTO aggregate_cursor(source,event_type,aggregate_id,version,event_id) VALUES (?,?,?,0,?) ON CONFLICT DO NOTHING",
                event.source(), event.type(), event.aggregateId(), event.eventId());
        long previous = db.queryForObject("SELECT version FROM aggregate_cursor WHERE source=? AND event_type=? AND aggregate_id=? FOR UPDATE", Long.class,
                event.source(), event.type(), event.aggregateId());
        if (event.version() < previous) return Result.STALE;
        if (event.version() == previous) throw new EventConflict();
        Result result = Result.SUPPRESSED;
        if (event.type().equals("NotificationRequested.v1")) {
            JsonNode d = event.detail();
            UUID employee = uuid(d, "recipientId"), request = uuid(d, "notificationRequestId");
            ObjectNode identity = requestIdentity(d);
            identity.put("source", event.source());
            String requestHash = hash(canonical(identity).toString());
            int newRequest = db.update("INSERT INTO notification_request(request_id,request_hash) VALUES (?,?) ON CONFLICT DO NOTHING", request, requestHash);
            if (newRequest == 0) {
                String existing = db.queryForObject("SELECT request_hash FROM notification_request WHERE request_id=?", String.class, request);
                if (!requestHash.equals(existing)) throw new EventConflict();
                result = Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM notification WHERE request_id=?)", Boolean.class, request)) ? Result.ACCEPTED : Result.SUPPRESSED;
            } else {
                db.update("INSERT INTO notification_preference(employee_id) VALUES (?) ON CONFLICT DO NOTHING", employee);
                boolean eligible = Boolean.TRUE.equals(db.queryForObject("SELECT local_opt_in FROM notification_preference WHERE employee_id=? FOR UPDATE", Boolean.class, employee));
                if (eligible) {
                    db.update("INSERT INTO notification(id,request_id,request_hash,employee_id,template_key,status) VALUES (?,?,?,?,?,'PENDING')",
                            UUID.randomUUID(), request, requestHash, employee, d.get("templateKey").asText());
                    result = Result.ACCEPTED;
                }
            }
        }
        db.update("UPDATE aggregate_cursor SET version=?, event_id=? WHERE source=? AND event_type=? AND aggregate_id=?",
                event.version(), event.eventId(), event.source(), event.type(), event.aggregateId());
        return result;
    }

    Validated validate(JsonNode envelope) {
        if (envelope == null || !envelope.isObject()) throw new InvalidEvent();
        String source = text(envelope, "source"), type = text(envelope, "detail-type");
        text(envelope, "id"); timestamp(envelope, "time", false);
        JsonNode d = envelope.get("detail");
        if (d == null || !d.isObject()) throw new InvalidEvent();
        boolean request = type.equals("NotificationRequested.v1")
            && Set.of("com.teampulse.challenge", "com.teampulse.eventtracking").contains(source);
        if (!request) throw new InvalidEvent();
        UUID eventId = uuid(d, "eventId");
        if (!d.path("eventVersion").isIntegralNumber() || !d.path("eventVersion").bigIntegerValue().equals(java.math.BigInteger.ONE)) throw new InvalidEvent();
        text(d, "correlationId"); timestamp(d, "occurredAt", true);
        String aggregateId = text(d, "aggregateId");
        if (aggregateId.length() > 300 || !d.path("aggregateVersion").isIntegralNumber() || !d.path("aggregateVersion").canConvertToLong() || d.path("aggregateVersion").asLong() < 1) throw new InvalidEvent();
        if (request) {
            UUID id = uuid(d, "notificationRequestId"); uuid(d, "recipientId"); uuid(d, "sourceEventId");
            if (!aggregateId.equals(id.toString()) || !Set.of("EMPLOYEE", "TEAM").contains(text(d, "recipientType"))) throw new InvalidEvent();
            String template = text(d, "templateKey"), reason = text(d, "requestReason");
            boolean allowed = switch (template) {
                case "LOCAL_CHALLENGE_JOINED" -> source.equals("com.teampulse.challenge") && reason.equals("CHALLENGE_JOINED");
                case "LOCAL_CHALLENGE_PROGRESS" -> source.equals("com.teampulse.challenge") && reason.equals("CHALLENGE_PROGRESS");
                case "LOCAL_BADGE" -> source.equals("com.teampulse.challenge") && reason.equals("BADGE_AWARDED");
                case "LOCAL_STREAK" -> source.equals("com.teampulse.eventtracking") && reason.equals("STREAK_MILESTONE");
                default -> false;
            };
            if (!allowed || !d.path("templateVariables").isObject() || !d.path("templateVariables").isEmpty()) throw new InvalidEvent();
        }
        ObjectNode identity = mapper.createObjectNode(); identity.put("source", source); identity.put("detail-type", type); identity.set("detail", d);
        return new Validated(source, type, eventId, aggregateId, d.path("aggregateVersion").asLong(), d, hash(canonical(identity).toString()));
    }
    private ObjectNode requestIdentity(JsonNode d) {
        ObjectNode node = mapper.createObjectNode(); REQUEST.forEach(f -> node.set(f, d.get(f))); return node;
    }
    private JsonNode canonical(JsonNode node) {
        if (node.isObject()) { ObjectNode sorted = mapper.createObjectNode(); TreeSet<String> keys = new TreeSet<>(); node.fieldNames().forEachRemaining(keys::add); keys.forEach(k -> sorted.set(k, canonical(node.get(k)))); return sorted; }
        if (node.isArray()) { var arr = mapper.createArrayNode(); node.forEach(x -> arr.add(canonical(x))); return arr; }
        return node;
    }
    private static String hash(String value) { try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); } catch (Exception ex) { throw new IllegalStateException(ex); } }
    private static String text(JsonNode node, String field) { JsonNode v = node.get(field); if (v == null || !v.isTextual() || v.asText().isBlank() || v.asText().length() > 300) throw new InvalidEvent(); return v.asText(); }
    private static UUID uuid(JsonNode node, String field) { String value = text(node, field); if (!SecurityConfiguration.isUuid(value)) throw new InvalidEvent(); return UUID.fromString(value); }
    private static OffsetDateTime timestamp(JsonNode node, String field, boolean utc) {
        try { OffsetDateTime value = OffsetDateTime.parse(text(node, field)); if (utc && !value.getOffset().equals(ZoneOffset.UTC)) throw new InvalidEvent(); return value; }
        catch (java.time.DateTimeException ex) { throw new InvalidEvent(); }
    }
}
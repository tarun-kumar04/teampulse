package com.teampulse.notification;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/me")
public class NotificationApi {
    private final JdbcTemplate db;
    public NotificationApi(JdbcTemplate db) { this.db = db; }
    record Preference(boolean localOptIn, String quietStart, String quietEnd, String quietZone) { }
    record Notification(UUID id, String templateKey, String status, java.time.Instant createdAt, java.time.Instant readAt) { }

    @GetMapping("/notification-preferences")
    Preference preference(@AuthenticationPrincipal Jwt jwt) { return preference(employee(jwt)); }
    private Preference preference(UUID id) {
        return db.query("SELECT local_opt_in,quiet_start,quiet_end,quiet_zone FROM notification_preference WHERE employee_id=?",
                (r, n) -> new Preference(r.getBoolean(1), r.getObject(2, LocalTime.class) == null ? null : r.getObject(2, LocalTime.class).toString(),
                        r.getObject(3, LocalTime.class) == null ? null : r.getObject(3, LocalTime.class).toString(), r.getString(4)), id)
                .stream().findFirst().orElse(new Preference(false, null, null, null));
    }
    @PatchMapping("/notification-preferences")
    @Transactional
    Preference update(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) {
        if (!body.isObject() || body.isEmpty()) throw new InvalidInput();
        body.fieldNames().forEachRemaining(f -> { if (!Set.of("localOptIn", "quietStart", "quietEnd", "quietZone").contains(f)) throw new InvalidInput(); });
        UUID id = employee(jwt);
        db.update("INSERT INTO notification_preference(employee_id) VALUES (?) ON CONFLICT DO NOTHING", id);
        db.queryForObject("SELECT employee_id FROM notification_preference WHERE employee_id=? FOR UPDATE", UUID.class, id);
        Preference old = preference(id);
        boolean opt = old.localOptIn();
        if (body.has("localOptIn")) { if (!body.get("localOptIn").isBoolean()) throw new InvalidInput(); opt = body.get("localOptIn").asBoolean(); }
        boolean hasQuiet = body.has("quietStart") || body.has("quietEnd") || body.has("quietZone");
        LocalTime start = old.quietStart() == null ? null : LocalTime.parse(old.quietStart());
        LocalTime end = old.quietEnd() == null ? null : LocalTime.parse(old.quietEnd());
        String zone = old.quietZone();
        if (hasQuiet) {
            if (!body.has("quietStart") || !body.has("quietEnd") || !body.has("quietZone")) throw new InvalidInput();
            if (body.get("quietStart").isNull() && body.get("quietEnd").isNull() && body.get("quietZone").isNull()) { start = null; end = null; zone = null; }
            else {
                if (!body.get("quietStart").isTextual() || !body.get("quietEnd").isTextual() || !body.get("quietZone").isTextual()) throw new InvalidInput();
                try { start = LocalTime.parse(body.get("quietStart").asText()); end = LocalTime.parse(body.get("quietEnd").asText()); zone = body.get("quietZone").asText(); ZoneId.of(zone); }
                catch (DateTimeException ex) { throw new InvalidInput(); }
                if (start.equals(end) || zone.length() > 100) throw new InvalidInput();
            }
        }
        db.update("UPDATE notification_preference SET local_opt_in=?,quiet_start=?,quiet_end=?,quiet_zone=? WHERE employee_id=?", opt, start, end, zone, id);
        if (!opt) db.update("UPDATE notification SET status='CANCELLED', lease_id=NULL, lease_until=NULL WHERE employee_id=? AND status IN ('PENDING','IN_FLIGHT')", id);
        return preference(id);
    }
    @GetMapping("/notifications")
    List<Notification> history(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue="50") int limit, @RequestParam(defaultValue="0") int offset) {
        if (limit < 1 || limit > 100 || offset < 0 || offset > 100000) throw new InvalidInput();
        return db.query("SELECT id,template_key,status,created_at,read_at FROM notification WHERE employee_id=? ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",
                (r, n) -> new Notification(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getTimestamp(4).toInstant(), r.getTimestamp(5) == null ? null : r.getTimestamp(5).toInstant()), employee(jwt), limit, offset);
    }
    @PatchMapping("/notifications/{id}/read")
    @Transactional
    void read(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody(required=false) JsonNode body) {
        if (body != null && (!body.isObject() || !body.isEmpty())) throw new InvalidInput();
        if (db.update("UPDATE notification SET read_at=COALESCE(read_at,now()) WHERE id=? AND employee_id=?", id, employee(jwt)) == 0) throw new NotFound();
    }
    private static UUID employee(Jwt jwt) { return UUID.fromString(jwt.getClaimAsString("employee_id")); }
}
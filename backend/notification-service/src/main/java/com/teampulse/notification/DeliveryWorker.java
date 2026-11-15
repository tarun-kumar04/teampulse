package com.teampulse.notification;

import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class DeliveryWorker {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final DeliveryProvider provider;
    private final boolean enabled;
    record Claim(UUID id, UUID employee, String template, UUID lease) { }
    public DeliveryWorker(JdbcTemplate db, TransactionTemplate tx, DeliveryProvider provider,
                          @Value("${teampulse.notification.local-delivery:false}") boolean enabled) {
        this.db = db; this.tx = tx; this.provider = provider; this.enabled = enabled;
    }
    @Scheduled(fixedDelayString = "${teampulse.notification.poll-ms:5000}", initialDelayString = "${teampulse.notification.initial-delay-ms:5000}")
    public void dispatch() {
        if (!enabled) return;
        // Bound each pass; abandoned leases are eligible for recovery after a crash.
        for (int i = 0; i < 50; i++) {
            Claim claim = tx.execute(s -> claim());
            if (claim == null) return;
            try {
                Boolean stillAllowed = db.queryForObject("SELECT EXISTS(SELECT 1 FROM notification n JOIN notification_preference p ON p.employee_id=n.employee_id WHERE n.id=? AND n.status='IN_FLIGHT' AND n.lease_id=? AND p.local_opt_in AND p.quiet_start IS NULL)", Boolean.class, claim.id(), claim.lease());
                if (!Boolean.TRUE.equals(stillAllowed)) {
                    db.update("UPDATE notification SET status='PENDING',lease_id=NULL,lease_until=NULL,next_attempt_at=now()+interval '1 minute' WHERE id=? AND status='IN_FLIGHT' AND lease_id=?", claim.id(), claim.lease());
                    continue;
                }
                provider.deliver(claim.id(), claim.employee(), render(claim.template()));
                db.update("UPDATE notification SET status='SENT',lease_id=NULL,lease_until=NULL WHERE id=? AND status='IN_FLIGHT' AND lease_id=?", claim.id(), claim.lease());
            } catch (RuntimeException ex) {
                // Never log provider exceptions: they may contain addresses or content.
                db.update("UPDATE notification SET status='PENDING',lease_id=NULL,lease_until=NULL,next_attempt_at=now()+interval '1 minute' WHERE id=? AND status='IN_FLIGHT' AND lease_id=?", claim.id(), claim.lease());
            }
        }
    }
    private Claim claim() {
        List<Claim> rows = db.query("SELECT n.id,n.employee_id,n.template_key FROM notification n JOIN notification_preference p ON p.employee_id=n.employee_id WHERE p.local_opt_in AND p.quiet_start IS NULL AND ((n.status='PENDING' AND n.next_attempt_at<=now()) OR (n.status='IN_FLIGHT' AND n.lease_until<=now())) ORDER BY n.created_at,n.id FOR UPDATE OF n SKIP LOCKED LIMIT 1",
                (r, n) -> new Claim(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), UUID.randomUUID()));
        if (rows.isEmpty()) return null;
        Claim c = rows.getFirst();
        db.update("UPDATE notification SET status='IN_FLIGHT',lease_id=?,lease_until=now()+interval '2 minutes',attempts=attempts+1 WHERE id=?", c.lease(), c.id());
        return c;
    }
    static String render(String template) {
        return switch (template) {
            case "LOCAL_CHALLENGE_JOINED" -> "You have a TeamPulse update.";
            case "LOCAL_CHALLENGE_PROGRESS" -> "You have a TeamPulse update.";
            case "LOCAL_BADGE" -> "You have a TeamPulse update.";
            case "LOCAL_STREAK" -> "You have a TeamPulse update.";
            default -> throw new IllegalArgumentException("Unknown template");
        };
    }
}
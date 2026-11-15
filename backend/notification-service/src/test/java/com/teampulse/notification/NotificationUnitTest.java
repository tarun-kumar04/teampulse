package com.teampulse.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.oauth2.jwt.JwtException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.springframework.jdbc.core.JdbcTemplate;

class NotificationUnitTest {
    static final ObjectMapper MAPPER = new ObjectMapper();
    static final String SECRET = "local-test-secret-at-least-thirty-two-bytes";
    static ObjectNode request(UUID event, UUID request, UUID employee) {
        ObjectNode e = MAPPER.createObjectNode(); e.put("source", "com.teampulse.challenge"); e.put("detail-type", "NotificationRequested.v1"); e.put("id", "transport"); e.put("time", "2026-01-01T00:00:00Z");
        ObjectNode d = e.putObject("detail"); d.put("eventId", event.toString()); d.put("eventVersion", 1); d.put("correlationId", "correlation"); d.put("occurredAt", "2026-01-01T00:00:00Z"); d.put("aggregateId", request.toString()); d.put("aggregateVersion", 1); d.put("notificationRequestId", request.toString()); d.put("recipientType", "EMPLOYEE"); d.put("recipientId", employee.toString()); d.put("templateKey", "LOCAL_CHALLENGE_JOINED"); d.put("sourceEventId", UUID.randomUUID().toString()); d.put("requestReason", "CHALLENGE_JOINED"); d.putObject("templateVariables"); return e;
    }
    static EventProcessor processor() { return new EventProcessor(mock(JdbcTemplate.class), MAPPER, new MockEnvironment().withProperty("spring.profiles.active", "test"), false); }
    static ObjectNode insight() {
        ObjectNode e = MAPPER.createObjectNode(); e.put("source", "com.teampulse.insight"); e.put("detail-type", "TeamInsightUpdated.v1"); e.put("id", "transport"); e.put("time", "2026-01-01T00:00:00Z");
        ObjectNode d = e.putObject("detail"); d.put("eventId", UUID.randomUUID().toString()); d.put("eventVersion", 1); d.put("correlationId", "correlation"); d.put("occurredAt", "2026-01-01T00:00:00Z"); d.put("aggregateId", "unapproved-aggregate"); d.put("aggregateVersion", 1); d.put("teamId", UUID.randomUUID().toString()); d.put("periodStart", "2025-12-01T00:00:00Z"); d.put("periodEnd", "2026-01-01T00:00:00Z"); d.putObject("metricSet"); d.put("participantCount", 5); d.put("thresholdApplied", true); return e;
    }

    @Test void onlyExactKnownSourcesAndEmptyVariablesAreAccepted() {
        EventProcessor p = processor(); ObjectNode e = request(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        assertDoesNotThrow(() -> p.validate(e));
        e.withObject("/detail/templateVariables").put("note", "private");
        assertThrows(EventProcessor.InvalidEvent.class, () -> p.validate(e));
        e.withObject("/detail/templateVariables").removeAll(); e.put("source", "com.teampulse.eventtracking");
        assertThrows(EventProcessor.InvalidEvent.class, () -> p.validate(e));
        e.put("detail-type", "ActivityCompleted.v1");
        assertThrows(EventProcessor.InvalidEvent.class, () -> p.validate(e));
    }

    @Test void rejectsProducerDomainEventsAndUnapprovedTeamInsightEvents() {
        EventProcessor p = processor();
        ObjectNode base = request(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        String[][] unsupported = {
                {"com.teampulse.eventtracking", "ActivityCompleted.v1"},
                {"com.teampulse.eventtracking", "StreakUpdated.v1"},
                {"com.teampulse.challenge", "ChallengeJoined.v1"},
                {"com.teampulse.challenge", "ChallengeProgressUpdated.v1"},
                {"com.teampulse.challenge", "BadgeAwarded.v1"},
                {"com.teampulse.habit", "HabitCreated.v1"},
                {"com.teampulse.habit", "HabitSharingChanged.v1"},
                {"com.teampulse.habit", "HabitDeleted.v1"},
                {"com.teampulse.identity", "TeamMembershipChanged.v1"},
                {"com.teampulse.identity", "EmployeeDeactivated.v1"},
                {"com.teampulse.insight", "TeamInsightUpdated.v1"}
        };
        for (String[] contract : unsupported) {
            ObjectNode event = base.deepCopy();
            event.put("source", contract[0]);
            event.put("detail-type", contract[1]);
            assertThrows(EventProcessor.InvalidEvent.class, () -> p.validate(event), contract[1]);
        }
    }
    @Test void rejectsBadVersionsWithoutIntegerTruncation() {
        EventProcessor p = processor(); ObjectNode e = request(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        for (String value : List.of("4294967297", "18446744073709551617", "-4294967295", "1.0", "\"1\"", "0")) {
            try { e.withObject("/detail").set("eventVersion", MAPPER.readTree(value)); } catch (java.io.IOException ex) { throw new AssertionError(ex); }
            assertThrows(EventProcessor.InvalidEvent.class, () -> p.validate(e), value);
        }
        e.withObject("/detail").put("eventVersion", 1).put("aggregateVersion", 0); assertThrows(EventProcessor.InvalidEvent.class, () -> p.validate(e));
    }
    @Test void additiveFieldsAreIgnoredButIncludedInCanonicalEventHash() {
        EventProcessor p = processor(); ObjectNode e = request(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        e.withObject("/detail").putObject("future").put("b", 2).put("a", 1);
        ObjectNode reordered = e.deepCopy(); reordered.withObject("/detail").putObject("future").put("a", 1).put("b", 2);
        assertEquals(p.validate(e).eventHash(), p.validate(reordered).eventHash());
        reordered.withObject("/detail/future").put("a", 3);
        assertNotEquals(p.validate(e).eventHash(), p.validate(reordered).eventHash());
    }
    @Test void unavailablePathsNeverTouchDatabaseAndUnapprovedInsightIsRejected() {
        JdbcTemplate db = mock(JdbcTemplate.class); MockEnvironment env = new MockEnvironment(); env.setActiveProfiles("test");
        EventProcessor disabled = new EventProcessor(db, MAPPER, env, false), enabled = new EventProcessor(db, MAPPER, env, true);
        ObjectNode request = request(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        assertThrows(EventProcessor.DeliveryUnavailable.class, () -> disabled.process(request));
        request.withObject("/detail").put("recipientType", "TEAM");
        assertThrows(EventProcessor.DeliveryUnavailable.class, () -> enabled.process(request));
        ObjectNode insight = insight();
        assertThrows(EventProcessor.InvalidEvent.class, () -> enabled.process(insight));
        insight.withObject("/detail").put("participantCount", -1);
        assertThrows(EventProcessor.InvalidEvent.class, () -> enabled.process(insight));
        verifyNoInteractions(db);
    }
    @Test void localProgressPlaceholderRequiresChallengeSourceAndMatchingReason() {
        EventProcessor p = processor(); ObjectNode e = request(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        e.withObject("/detail").put("templateKey", "LOCAL_CHALLENGE_PROGRESS").put("requestReason", "CHALLENGE_PROGRESS");
        assertDoesNotThrow(() -> p.validate(e));
        e.withObject("/detail").put("requestReason", "CHALLENGE_JOINED");
        assertThrows(EventProcessor.InvalidEvent.class, () -> p.validate(e));
        e.withObject("/detail").put("requestReason", "CHALLENGE_PROGRESS"); e.put("source", "com.teampulse.eventtracking");
        assertThrows(EventProcessor.InvalidEvent.class, () -> p.validate(e));
    }
    @Test void genericTemplatesDoNotContainActivityInformation() {
        assertEquals("You have a TeamPulse update.", DeliveryWorker.render("LOCAL_BADGE"));
        assertEquals(DeliveryWorker.render("LOCAL_BADGE"), DeliveryWorker.render("LOCAL_STREAK"));
        assertEquals(DeliveryWorker.render("LOCAL_BADGE"), DeliveryWorker.render("LOCAL_CHALLENGE_PROGRESS"));
        assertThrows(IllegalArgumentException.class, () -> DeliveryWorker.render("unapproved"));
    }
    @Test void verifiesRealSignedJwtAndRequiredClaims() throws Exception {
        MockEnvironment env = new MockEnvironment(); env.setActiveProfiles("test");
        var decoder = new SecurityConfiguration().jwtDecoder(env, "http://teampulse.local/issuer", "teampulse-api", SECRET);
        Instant now = Instant.now();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().issuer("http://teampulse.local/issuer").audience("teampulse-api")
                .subject("opaque-subject").jwtID("token-id").issueTime(Date.from(now.minusSeconds(5))).notBeforeTime(Date.from(now.minusSeconds(5)))
                .expirationTime(Date.from(now.plusSeconds(300))).claim("employee_id", UUID.randomUUID().toString()).claim("roles", List.of("EMPLOYEE"));
        assertDoesNotThrow(() -> decoder.decode(sign(claims.build(), SECRET)));
        assertThrows(JwtException.class, () -> decoder.decode(sign(claims.audience("other").build(), SECRET)));
        assertThrows(JwtException.class, () -> decoder.decode(sign(claims.audience("teampulse-api").claim("roles", List.of("ROOT")).build(), SECRET)));
        assertThrows(JwtException.class, () -> decoder.decode(sign(claims.claim("roles", List.of("EMPLOYEE")).build(), "different-test-secret-at-least-32-bytes")));
        assertThrows(JwtException.class, () -> decoder.decode(sign(claims.expirationTime(Date.from(now.minusSeconds(90))).build(), SECRET)));
    }
    static String sign(JWTClaimsSet claims, String secret) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims); jwt.sign(new MACSigner(secret)); return jwt.serialize();
    }
}
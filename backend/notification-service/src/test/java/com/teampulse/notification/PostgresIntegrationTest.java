package com.teampulse.notification;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"teampulse.jwt.issuer=http://teampulse.local/issuer", "teampulse.jwt.audience=teampulse-api", "teampulse.jwt.local-secret=local-test-secret-at-least-thirty-two-bytes", "teampulse.notification.local-delivery=true", "teampulse.notification.initial-delay-ms=3600000"})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PostgresIntegrationTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) { r.add("spring.datasource.url", POSTGRES::getJdbcUrl); r.add("spring.datasource.username", POSTGRES::getUsername); r.add("spring.datasource.password", POSTGRES::getPassword); }
    @Autowired JdbcTemplate db;
    @Autowired EventProcessor processor;
    @Autowired EventBridgeIngestionAdapter eventBridge;
    @Autowired DeliveryWorker worker;
    @Autowired MockMvc mvc;
    @MockitoBean DeliveryProvider provider;
    UUID employee;
    @BeforeEach void reset() {
        db.update("DELETE FROM notification"); db.update("DELETE FROM notification_request"); db.update("DELETE FROM processed_event"); db.update("DELETE FROM aggregate_cursor"); db.update("DELETE FROM notification_preference");
        employee = UUID.randomUUID(); db.update("INSERT INTO notification_preference(employee_id,local_opt_in) VALUES (?,true)", employee); org.mockito.Mockito.reset(provider);
    }
    ObjectNode event() { return NotificationUnitTest.request(UUID.randomUUID(), UUID.randomUUID(), employee); }
    @Test void eventBridgeDeliveryDeduplicatesConflictsAndRejectsStaleVersionsAtomically() {
        ObjectNode e = event();
        assertEquals(EventProcessor.Result.ACCEPTED, eventBridge.handle(e));
        assertEquals(EventProcessor.Result.DUPLICATE, eventBridge.handle(e));
        ObjectNode changed = e.deepCopy(); changed.withObject("/detail").put("recipientId", UUID.randomUUID().toString());
        assertThrows(EventProcessor.EventConflict.class, () -> processor.process(changed));
        ObjectNode v2 = e.deepCopy(); v2.withObject("/detail").put("eventId", UUID.randomUUID().toString()).put("aggregateVersion", 2);
        assertEquals(EventProcessor.Result.ACCEPTED, processor.process(v2));
        ObjectNode stale = e.deepCopy(); stale.withObject("/detail").put("eventId", UUID.randomUUID().toString());
        assertEquals(EventProcessor.Result.STALE, processor.process(stale));
        ObjectNode conflict = v2.deepCopy(); conflict.withObject("/detail").put("eventId", UUID.randomUUID().toString()).put("aggregateVersion", 3).put("recipientId", UUID.randomUUID().toString());
        assertThrows(EventProcessor.EventConflict.class, () -> processor.process(conflict));
        assertEquals(1, db.queryForObject("SELECT count(*) FROM notification", Integer.class));
        assertEquals(3, db.queryForObject("SELECT count(*) FROM processed_event", Integer.class));
    }
    @Test void simultaneousDeliveryOfSameEventCreatesOneNotification() throws Exception {
        ObjectNode e = event();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> processor.process(e)); var two = pool.submit(() -> processor.process(e));
            assertNotEquals(one.get(), two.get());
        }
        assertEquals(1, db.queryForObject("SELECT count(*) FROM notification", Integer.class));
    }
    @Test void eventBridgePropagatesDatabaseFailureAndReplayCreatesOnlyOneNotification() {
        ObjectNode e = event();
        db.execute("ALTER TABLE notification ADD CONSTRAINT force_test_failure CHECK (false) NOT VALID");
        try {
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> eventBridge.handle(e));
            assertEquals(0, db.queryForObject("SELECT count(*) FROM processed_event", Integer.class));
            assertEquals(0, db.queryForObject("SELECT count(*) FROM aggregate_cursor", Integer.class));
            assertEquals(0, db.queryForObject("SELECT count(*) FROM notification_request", Integer.class));
        } finally { db.execute("ALTER TABLE notification DROP CONSTRAINT force_test_failure"); }
        assertEquals(EventProcessor.Result.ACCEPTED, eventBridge.handle(e));
        assertEquals(EventProcessor.Result.DUPLICATE, eventBridge.handle(e));
        assertEquals(1, db.queryForObject("SELECT count(*) FROM notification", Integer.class));
    }
    void assertNoEventState() {
        for (String table : java.util.List.of("processed_event", "aggregate_cursor", "notification_request", "notification"))
            assertEquals(0, db.queryForObject("SELECT count(*) FROM " + table, Integer.class), table);
    }
    @Test void unavailableDeliveryDoesNotAcknowledgeAndCanBeReplayed() {
        var env = new org.springframework.mock.env.MockEnvironment(); env.setActiveProfiles("test");
        var disabled = new EventProcessor(db, NotificationUnitTest.MAPPER, env, false);
        ObjectNode e = event();
        assertThrows(EventProcessor.DeliveryUnavailable.class, () -> disabled.process(e));
        assertNoEventState();
        assertEquals(EventProcessor.Result.ACCEPTED, processor.process(e));
        assertThrows(EventProcessor.DeliveryUnavailable.class, () -> disabled.process(e));
        assertEquals(1, db.queryForObject("SELECT count(*) FROM processed_event", Integer.class));
    }
    @Test void teamRequestsRemainUnavailableAndUnapprovedInsightEventsAreRejectedWithoutState() {
        ObjectNode team = event(); team.withObject("/detail").put("recipientType", "TEAM");
        assertThrows(EventProcessor.DeliveryUnavailable.class, () -> processor.process(team));
        assertThrows(EventProcessor.DeliveryUnavailable.class, () -> processor.process(team));
        ObjectNode insight = NotificationUnitTest.insight();
        insight.withObject("/detail").put("aggregateId", "unapproved-private-content");
        assertThrows(EventProcessor.InvalidEvent.class, () -> processor.process(insight));
        assertThrows(EventProcessor.InvalidEvent.class, () -> processor.process(insight));
        assertNoEventState();
    }
    @Test void invalidVersionsAndUnsupportedInsightEventsNeverPersistState() {
        ObjectNode request = event(); request.withObject("/detail").put("eventVersion", 4294967297L);
        assertThrows(EventProcessor.InvalidEvent.class, () -> processor.process(request));
        ObjectNode insight = NotificationUnitTest.insight(); insight.withObject("/detail").put("periodEnd", "2025-11-01T00:00:00Z");
        assertThrows(EventProcessor.InvalidEvent.class, () -> processor.process(insight));
        assertNoEventState();
    }
    @Test void optionalFieldsAreHashedNotPersistedAndConflictsRollBack() {
        ObjectNode e = event(); e.withObject("/detail").putObject("future").put("b", 2).put("a", "sentinel-not-for-storage");
        assertEquals(EventProcessor.Result.ACCEPTED, processor.process(e));
        ObjectNode reordered = e.deepCopy(); reordered.withObject("/detail").putObject("future").put("a", "sentinel-not-for-storage").put("b", 2);
        reordered.put("id", "different-transport");
        assertEquals(EventProcessor.Result.DUPLICATE, processor.process(reordered));
        reordered.withObject("/detail/future").put("b", 3);
        assertThrows(EventProcessor.EventConflict.class, () -> processor.process(reordered));
        ObjectNode next = reordered.deepCopy(); next.withObject("/detail").put("eventId", UUID.randomUUID().toString()).put("aggregateVersion", 2);
        assertEquals(EventProcessor.Result.ACCEPTED, processor.process(next));
        assertEquals(2, db.queryForObject("SELECT count(*) FROM processed_event", Integer.class));
        assertEquals(1, db.queryForObject("SELECT count(*) FROM notification", Integer.class));
        for (String table : java.util.List.of("processed_event", "aggregate_cursor", "notification_request", "notification")) {
            String rows = db.queryForObject("SELECT coalesce(string_agg(row_to_json(t)::text, ''), '') FROM " + table + " t", String.class);
            assertFalse(rows.contains("sentinel-not-for-storage"), table);
        }
    }
    @Test void optOutIsSuppressedAndReplayDoesNotCreateNotification() {
        db.update("UPDATE notification_preference SET local_opt_in=false,quiet_start='22:00',quiet_end='07:00',quiet_zone='UTC' WHERE employee_id=?", employee);
        ObjectNode suppressed = event(); assertEquals(EventProcessor.Result.SUPPRESSED, processor.process(suppressed));
        db.update("UPDATE notification_preference SET local_opt_in=true WHERE employee_id=?", employee);
        assertEquals(EventProcessor.Result.DUPLICATE, processor.process(suppressed));
        assertEquals(0, db.queryForObject("SELECT count(*) FROM notification", Integer.class));
    }
    @Test void quietHoursKeepOptedInRequestPendingUntilCleared() throws Exception {
        db.update("UPDATE notification_preference SET local_opt_in=true,quiet_start='22:00',quiet_end='07:00',quiet_zone='UTC' WHERE employee_id=?", employee);
        ObjectNode e = event(); e.withObject("/detail").put("templateKey", "LOCAL_CHALLENGE_PROGRESS").put("requestReason", "CHALLENGE_PROGRESS");
        assertEquals(EventProcessor.Result.ACCEPTED, processor.process(e));
        assertEquals(EventProcessor.Result.DUPLICATE, processor.process(e));
        worker.dispatch(); verifyNoInteractions(provider);
        assertEquals("PENDING", db.queryForObject("SELECT status FROM notification", String.class));
        var me = jwt().jwt(j -> j.claim("employee_id", employee.toString())).authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"));
        mvc.perform(patch("/v1/me/notification-preferences").with(me).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quietStart\":null,\"quietEnd\":null,\"quietZone\":null}")).andExpect(status().isOk());
        worker.dispatch();
        assertEquals("SENT", db.queryForObject("SELECT status FROM notification", String.class));
        verify(provider).deliver(any(), eq(employee), eq("You have a TeamPulse update."));
    }
        @Test void preferenceStoresTheSubmittedIanaTimeZoneIdentifier() throws Exception {
        var me = jwt().jwt(j -> j.claim("employee_id", employee.toString()))
            .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"));
        mvc.perform(patch("/v1/me/notification-preferences").with(me)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quietStart\":\"22:00\",\"quietEnd\":\"07:00\",\"quietZone\":\"Asia/Kolkata\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.quietZone").value("Asia/Kolkata"));
        assertEquals("Asia/Kolkata", db.queryForObject(
            "SELECT quiet_zone FROM notification_preference WHERE employee_id=?", String.class, employee));
        }
    @Test void optOutCancelsDeferredNotification() throws Exception {
        db.update("UPDATE notification_preference SET quiet_start='22:00',quiet_end='07:00',quiet_zone='UTC' WHERE employee_id=?", employee);
        assertEquals(EventProcessor.Result.ACCEPTED, processor.process(event()));
        var me = jwt().jwt(j -> j.claim("employee_id", employee.toString())).authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"));
        mvc.perform(patch("/v1/me/notification-preferences").with(me).contentType(MediaType.APPLICATION_JSON).content("{\"localOptIn\":false}")).andExpect(status().isOk());
        db.update("UPDATE notification_preference SET local_opt_in=true,quiet_start=NULL,quiet_end=NULL,quiet_zone=NULL WHERE employee_id=?", employee);
        worker.dispatch(); verifyNoInteractions(provider);
        assertEquals("CANCELLED", db.queryForObject("SELECT status FROM notification", String.class));
    }
    @Test void failureAndExpiredLeaseRemainRecoverable() {
        processor.process(event());
        doThrow(new IllegalStateException("private provider detail")).doNothing().when(provider).deliver(any(), any(), anyString());
        worker.dispatch(); assertEquals("PENDING", db.queryForObject("SELECT status FROM notification", String.class));
        db.update("UPDATE notification SET status='IN_FLIGHT',lease_id=?,lease_until=now()-interval '1 second'", UUID.randomUUID());
        worker.dispatch(); assertEquals("SENT", db.queryForObject("SELECT status FROM notification", String.class));
        verify(provider, times(2)).deliver(any(), eq(employee), eq("You have a TeamPulse update."));
    }
    @Test void selfServiceAuthorizationPreferencesAndSafe404() throws Exception {
        processor.process(event()); UUID id = db.queryForObject("SELECT id FROM notification", UUID.class);
        var me = jwt().jwt(j -> j.claim("employee_id", employee.toString())).authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"));
        var other = jwt().jwt(j -> j.claim("employee_id", UUID.randomUUID().toString())).authorities(new SimpleGrantedAuthority("ROLE_MANAGER"));
        mvc.perform(get("/v1/me/notifications")).andExpect(status().isUnauthorized()).andExpect(header().string("Cache-Control", "private, no-store"));
        mvc.perform(get("/v1/me/notifications").with(me)).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id.toString()));
        mvc.perform(get("/v1/me/notifications").with(other)).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(patch("/v1/me/notifications/{id}/read", id).with(other)).andExpect(status().isNotFound());
        mvc.perform(patch("/v1/me/notifications/{id}/read", id).with(me)).andExpect(status().isOk());
        mvc.perform(patch("/v1/me/notification-preferences").with(me).contentType(MediaType.APPLICATION_JSON).content("{\"employeeId\":\"" + UUID.randomUUID() + "\"}")).andExpect(status().isUnprocessableEntity());
        mvc.perform(patch("/v1/me/notification-preferences").with(me).contentType(MediaType.APPLICATION_JSON).content("{\"localOptIn\":false}")).andExpect(status().isOk());
        assertEquals("CANCELLED", db.queryForObject("SELECT status FROM notification", String.class));
        mvc.perform(get("/v1/me/notifications").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))).andExpect(status().isForbidden());
    }
    @Test void httpRequiresValidSignedAudienceAndOwnerClaims() throws Exception {
        var now = java.time.Instant.now();
        var claims = new com.nimbusds.jwt.JWTClaimsSet.Builder().issuer("http://teampulse.local/issuer").audience("teampulse-api").subject("subject").jwtID("id")
                .issueTime(java.util.Date.from(now.minusSeconds(1))).notBeforeTime(java.util.Date.from(now.minusSeconds(1))).expirationTime(java.util.Date.from(now.plusSeconds(60)))
                .claim("employee_id", employee.toString()).claim("roles", java.util.List.of("EMPLOYEE"));
        String valid = NotificationUnitTest.sign(claims.build(), NotificationUnitTest.SECRET);
        mvc.perform(get("/v1/me/notification-preferences").header("Authorization", "Bearer " + valid)).andExpect(status().isOk()).andExpect(jsonPath("$.localOptIn").value(true));
        String bad = NotificationUnitTest.sign(claims.audience("wrong").build(), NotificationUnitTest.SECRET);
        mvc.perform(get("/v1/me/notification-preferences").header("Authorization", "Bearer " + bad)).andExpect(status().isUnauthorized());
    }
}
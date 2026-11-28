package com.teampulse.identity;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jwt.SignedJWT;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.identity.api.CreateTeamRequest;
import com.teampulse.identity.api.EmployeePatchRequest;
import com.teampulse.identity.api.EmployeeProvisionRequest;
import com.teampulse.identity.api.TeamMembershipAuthorizationRequest;
import com.teampulse.identity.domain.EmployeeRole;
import com.teampulse.identity.service.IdentityManagementService;
import com.teampulse.identity.service.IdentityOutboxDeliveryService;
import com.teampulse.identity.service.MembershipAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdentityServiceIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("teampulse_identity")
            .withUsername("identity")
            .withPassword("test-password");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired private JdbcTemplate jdbc;
    @Autowired private IdentityManagementService management;
    @Autowired private MembershipAuthorizationService authorization;
    @Autowired private IdentityOutboxDeliveryService outboxDelivery;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtDecoder jwtDecoder;

    @BeforeEach
    void clear() {
        jdbc.execute("TRUNCATE identity_outbox_events, team_memberships, employee_roles, employees, teams CASCADE");
    }

    @Test
    void membershipVersionIncrementsForAddRemoveRejoinAndDuplicateCommandsAreIdempotent() {
        UUID employeeId = employee("subject-a");
        UUID teamId = team("Wellness");
        UUID correlationId = UUID.randomUUID();

        var firstAdd = management.setMembership(employeeId, teamId, true, correlationId);
        var duplicateAdd = management.setMembership(employeeId, teamId, true, correlationId);
        var remove = management.setMembership(employeeId, teamId, false, correlationId);
        var rejoin = management.setMembership(employeeId, teamId, true, correlationId);

        assertThat(firstAdd.membershipVersion()).isEqualTo(1);
        assertThat(duplicateAdd.membershipVersion()).isEqualTo(1);
        assertThat(remove.membershipVersion()).isEqualTo(2);
        assertThat(rejoin.membershipVersion()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_outbox_events "
                + "WHERE event_type='TeamMembershipChanged.v1'", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT aggregate_version FROM identity_outbox_events "
                + "WHERE aggregate_type='TEAM_MEMBERSHIP' ORDER BY aggregate_version", Long.class))
                .containsExactly(1L, 2L, 3L);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT event_id) FROM identity_outbox_events "
                + "WHERE event_type='TeamMembershipChanged.v1'", Integer.class)).isEqualTo(3);
    }

    @Test
    void outboxDeliveryUsesPersistedIdAndMarksOnlySuccessfulPublish() {
        UUID employeeId = employee("outbox-subject");
        UUID teamId = team("Outbox team");
        management.setMembership(employeeId, teamId, true, UUID.randomUUID());
        UUID persistedId = jdbc.queryForObject("SELECT event_id FROM identity_outbox_events LIMIT 1", UUID.class);

        assertThat(outboxDelivery.dispatchNext((eventId, type, aggregate, aggregateId, version,
                                                correlation, occurred, payload) -> {
            assertThat(eventId).isEqualTo(persistedId);
            assertThat(payload.get("eventId").asText()).isEqualTo(persistedId.toString());
            throw new IllegalStateException("simulated transport failure");
        })).isTrue();
        assertThat(jdbc.queryForObject("SELECT published_at IS NULL FROM identity_outbox_events WHERE event_id=?",
                Boolean.class, persistedId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT attempt_count FROM identity_outbox_events WHERE event_id=?",
                Integer.class, persistedId)).isEqualTo(1);
    }

    @Test
    void concurrentDispatchersSkipAnEventClaimedByAnotherTransaction() throws Exception {
        UUID employeeId = employee("concurrent-outbox-subject");
        UUID teamId = team("Concurrent outbox team");
        management.setMembership(employeeId, teamId, true, UUID.randomUUID());
        CountDownLatch firstPublishStarted = new CountDownLatch(1);
        CountDownLatch allowFirstToFinish = new CountDownLatch(1);
        AtomicInteger publishCalls = new AtomicInteger();
        ExecutorService workers = Executors.newFixedThreadPool(2);

        try {
            var first = workers.submit(() -> outboxDelivery.dispatchNext((id, type, aggregate, aggregateId, version,
                                                                          correlation, occurred, payload) -> {
                publishCalls.incrementAndGet();
                firstPublishStarted.countDown();
                try {
                    if (!allowFirstToFinish.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting to release first publisher");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Publisher was interrupted", interrupted);
                }
            }));
            assertThat(firstPublishStarted.await(5, TimeUnit.SECONDS)).isTrue();

            var second = workers.submit(() -> outboxDelivery.dispatchNext((id, type, aggregate, aggregateId, version,
                                                                           correlation, occurred, payload) -> publishCalls.incrementAndGet()));
            assertThat(second.get(5, TimeUnit.SECONDS)).isFalse();
            allowFirstToFinish.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(publishCalls).hasValue(1);
        } finally {
            allowFirstToFinish.countDown();
            workers.shutdownNow();
        }
    }

    @Test
    void deactivationAndReactivationAdvanceLifecycleAndMembershipVersionsWithoutRestoringMembership() {
        UUID employeeId = employee("subject-b");
        UUID teamId = team("Team B");
        management.setMembership(employeeId, teamId, true, UUID.randomUUID());

        var deactivated = management.updateEmployee(employeeId, new EmployeePatchRequest(false, null), UUID.randomUUID());
        var reactivated = management.updateEmployee(employeeId, new EmployeePatchRequest(true, null), UUID.randomUUID());

        assertThat(deactivated.lifecycleGeneration()).isEqualTo(2);
        assertThat(reactivated.lifecycleGeneration()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT active FROM team_memberships WHERE employee_id=? AND team_id=?",
                Boolean.class, employeeId, teamId)).isFalse();
        assertThat(jdbc.queryForObject("SELECT membership_version FROM team_memberships WHERE employee_id=? AND team_id=?",
                Long.class, employeeId, teamId)).isEqualTo(2L);
        JsonNode event = jdbc.queryForObject("SELECT payload FROM identity_outbox_events "
                + "WHERE event_type='EmployeeDeactivated.v1'", (rs, row) -> {
            try { return objectMapper.readTree(rs.getString(1)); }
            catch (Exception ex) { throw new IllegalStateException(ex); }
        });
        assertThat(event.get("lifecycleGeneration").asLong()).isEqualTo(2L);
        assertThat(event.get("aggregateVersion").asLong()).isEqualTo(2L);
        assertThat(event.get("correlationId").asText()).isNotBlank();

        var denied = authorization.authorize(new TeamMembershipAuthorizationRequest(teamId, employeeId, List.of()));
        assertThat(denied.viewerAuthorized()).isFalse();
    }

    @Test
    void deactivationEventCarriesLifecycleGenerationAndRejoinUsesNewMembershipVersion() throws Exception {
        UUID employeeId = employee("generation-subject");
        UUID teamId = team("Generation team");
        UUID correlationId = UUID.randomUUID();
        management.setMembership(employeeId, teamId, true, correlationId);
        management.updateEmployee(employeeId, new EmployeePatchRequest(false, null), correlationId);

        JsonNode deactivation = jdbc.queryForObject("SELECT payload FROM identity_outbox_events "
                + "WHERE event_type='EmployeeDeactivated.v1'", (rs, row) -> {
            try { return objectMapper.readTree(rs.getString(1)); }
            catch (Exception ex) { throw new IllegalStateException(ex); }
        });
        assertThat(deactivation.get("lifecycleGeneration").asLong()).isEqualTo(2L);
        assertThat(deactivation.get("aggregateVersion").asLong()).isEqualTo(2L);
        assertThat(deactivation.get("correlationId").asText()).isEqualTo(correlationId.toString());

        management.updateEmployee(employeeId, new EmployeePatchRequest(true, null), correlationId);
        assertThat(authorization.authorize(new TeamMembershipAuthorizationRequest(teamId, employeeId, List.of()))
                .viewerAuthorized()).isFalse();
        var joined = management.setMembership(employeeId, teamId, true, correlationId);
        assertThat(joined.membershipVersion()).isEqualTo(3L);
        assertThat(authorization.authorize(new TeamMembershipAuthorizationRequest(teamId, employeeId, List.of()))
                .viewerAuthorized()).isTrue();
    }

    @Test
    void authorizationDeniesNonMembersAndInactiveOwnersAndDeduplicatesOwnerIds() {
        UUID viewer = employee("viewer");
        UUID owner = employee("owner");
        UUID inactiveOwner = employee("inactive-owner");
        UUID teamId = team("Team C");
        management.setMembership(viewer, teamId, true, UUID.randomUUID());
        management.setMembership(owner, teamId, true, UUID.randomUUID());
        management.setMembership(inactiveOwner, teamId, true, UUID.randomUUID());

        var current = authorization.authorize(new TeamMembershipAuthorizationRequest(
                teamId, viewer, List.of(owner, owner, UUID.randomUUID())));
        assertThat(current.viewerAuthorized()).isTrue();
        assertThat(current.viewerMembershipVersion()).isEqualTo(1L);
        assertThat(current.ownerMembershipVersions()).containsOnly(Map.entry(owner, 1L));
        assertThat(current.ownerLifecycleGenerations()).containsOnly(Map.entry(owner, 1L));

        management.updateEmployee(inactiveOwner, new EmployeePatchRequest(false, null), UUID.randomUUID());
        var afterDeactivate = authorization.authorize(new TeamMembershipAuthorizationRequest(
                teamId, viewer, List.of(owner, inactiveOwner)));
        assertThat(afterDeactivate.ownerMembershipVersions()).containsOnly(Map.entry(owner, 1L));
        assertThat(afterDeactivate.ownerLifecycleGenerations()).containsOnly(Map.entry(owner, 1L));

        UUID outsider = employee("outsider");
        var denied = authorization.authorize(new TeamMembershipAuthorizationRequest(teamId, outsider, List.of(owner)));
        assertThat(denied.viewerAuthorized()).isFalse();
        assertThat(denied.ownerMembershipVersions()).isEmpty();
        assertThat(denied.ownerLifecycleGenerations()).isEmpty();
    }

    @Test
    void internalEndpointRequiresWorkloadTokenAndReturnsCurrentMembershipVersions() throws Exception {
        UUID viewer = employee("api-viewer");
        UUID owner = employee("api-owner");
        UUID teamId = team("Internal API");
        management.setMembership(viewer, teamId, true, UUID.randomUUID());
        management.setMembership(owner, teamId, true, UUID.randomUUID());
        String body = objectMapper.writeValueAsString(new TeamMembershipAuthorizationRequest(
                teamId, viewer, List.of(owner, owner, UUID.randomUUID())));

        mvc.perform(post("/internal/v1/team-membership/authorize").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/v1/team-membership/authorize")
                        .header("Authorization", "Bearer test-only-workload-token")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.viewerAuthorized").value(true))
                .andExpect(jsonPath("$.viewerMembershipVersion").value(1))
                .andExpect(jsonPath("$.ownerMembershipVersions." + owner).value(1))
                .andExpect(jsonPath("$.ownerLifecycleGenerations." + owner).value(1));

        management.updateEmployee(owner, new EmployeePatchRequest(false, null), UUID.randomUUID());
        management.updateEmployee(owner, new EmployeePatchRequest(true, null), UUID.randomUUID());
        management.setMembership(owner, teamId, true, UUID.randomUUID());
        mvc.perform(post("/internal/v1/team-membership/authorize")
                        .header("Authorization", "Bearer test-only-workload-token")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.viewerAuthorized").value(true))
                .andExpect(jsonPath("$.ownerMembershipVersions." + owner).value(3))
                .andExpect(jsonPath("$.ownerLifecycleGenerations." + owner).value(3));

        mvc.perform(post("/internal/v1/team-membership/authorize")
                        .header("Authorization", "Bearer incorrect-workload-token")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());

        UUID outsider = employee("internal-outsider");
        String deniedBody = objectMapper.writeValueAsString(
                new TeamMembershipAuthorizationRequest(teamId, outsider, List.of(owner)));
        mvc.perform(post("/internal/v1/team-membership/authorize")
                        .header("Authorization", "Bearer test-only-workload-token")
                        .contentType(MediaType.APPLICATION_JSON).content(deniedBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.viewerAuthorized").value(false))
                .andExpect(jsonPath("$.ownerMembershipVersions").isEmpty())
                .andExpect(jsonPath("$.ownerLifecycleGenerations").isEmpty());

        List<UUID> tooManyOwners = java.util.stream.IntStream.range(0, 101)
                .mapToObj(index -> UUID.randomUUID()).toList();
        String oversized = objectMapper.writeValueAsString(
                new TeamMembershipAuthorizationRequest(teamId, viewer, tooManyOwners));
        mvc.perform(post("/internal/v1/team-membership/authorize")
                        .header("Authorization", "Bearer test-only-workload-token")
                        .contentType(MediaType.APPLICATION_JSON).content(oversized))
                .andExpect(status().isBadRequest());
    }

    @Test
    void adminLifecycleRoutesRequireAdminRole() throws Exception {
        mvc.perform(get("/v1/admin/employees"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/v1/admin/teams").with(jwt().authorities(
                                new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_EMPLOYEE")))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"Denied\"}"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/v1/admin/teams").with(jwt().authorities(
                                new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN")))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"Authorized\"}"))
                .andExpect(status().isCreated());

        mvc.perform(get("/v1/admin/teams").with(jwt().authorities(
                        new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_EMPLOYEE"))))
                .andExpect(status().isForbidden());

        UUID teamId = team("Listed team");
        mvc.perform(get("/v1/admin/teams").with(jwt().authorities(
                        new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    JsonNode teams = objectMapper.readTree(
                            result.getResponse().getContentAsString()
                    );

                    assertThat(teams.findValuesAsText("teamId"))
                            .contains(teamId.toString());

                    assertThat(teams.findValuesAsText("displayName"))
                            .contains("Listed team");
                });
    }

    @Test
    void passwordLoginSuccessIncorrectUnknownDisabledAndInactivePayload() throws Exception {
        UUID activeId = employee("login-active");
        UUID inactiveId = employee("login-inactive");
        management.updateEmployee(inactiveId, new EmployeePatchRequest(false, null), UUID.randomUUID());
        UUID disabledId = employee("login-disabled");

        jdbc.update("INSERT INTO employee_credentials (employee_id, username, password_hash, enabled, password_changed_at, created_at) VALUES (?, ?, ?, ?, now(), now())",
                activeId, "Active.User", passwordEncoder.encode("secret"), true);
        jdbc.update("INSERT INTO employee_credentials (employee_id, username, password_hash, enabled, password_changed_at, created_at) VALUES (?, ?, ?, ?, now(), now())",
                disabledId, "disabled.user", passwordEncoder.encode("secret"), false);
        jdbc.update("INSERT INTO employee_credentials (employee_id, username, password_hash, enabled, password_changed_at, created_at) VALUES (?, ?, ?, ?, now(), now())",
                inactiveId, "inactive.user", passwordEncoder.encode("secret"), true);

        UUID loginTeamId = team("Login team");
        management.setMembership(activeId, loginTeamId, true, UUID.randomUUID());

        var loginResult = mvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"  ACTIVE.USER  \",\"password\":\"secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.employeeId").value(activeId.toString()))
                .andExpect(jsonPath("$.accessToken").isString())
                .andReturn();
        JsonNode loginJson = objectMapper.readTree(loginResult.getResponse().getContentAsString());
        String accessToken = loginJson.get("accessToken").asText();
        assertThat(SignedJWT.parse(accessToken).getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.HS256);
        var jwt = jwtDecoder.decode(accessToken);
        assertThat(jwt.getSubject()).isNotBlank();
        assertThat(jwt.getClaimAsString("employee_id")).isEqualTo(activeId.toString());
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("EMPLOYEE");
        assertThat(jwt.getClaimAsStringList("team_ids")).contains(loginTeamId.toString());
        assertThat(jwt.getId()).isNotBlank();
        assertThat(jwt.getIssuer().toString()).isEqualTo("http://teampulse.test/issuer");
        assertThat(jwt.getAudience()).contains("teampulse-api");
        assertThat(jwt.getExpiresAt()).isAfter(jwt.getIssuedAt());
    }

    private UUID employee(String subject) {
        return management.provisionEmployee(new EmployeeProvisionRequest(subject,
                Set.of(EmployeeRole.EMPLOYEE), true)).employeeId();
    }

    private UUID team(String name) {
        return management.createTeam(new CreateTeamRequest(name)).teamId();
    }
}

package com.teampulse.habit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.teampulse.habit.api.ShareHabitRequest;
import com.teampulse.habit.api.CreateHabitRequest;
import com.teampulse.habit.domain.EmployeeDeactivatedEvent;
import com.teampulse.habit.domain.HabitShare;
import com.teampulse.habit.domain.SharedHabitField;
import com.teampulse.habit.domain.TeamMembershipChangedEvent;
import com.teampulse.habit.domain.SharedHabitField;
import com.teampulse.habit.security.IdentityAuthorizationClient;
import com.teampulse.habit.security.IdentityAuthorizationResult;
import com.teampulse.habit.security.IdentityUnavailableException;
import com.teampulse.habit.service.IdentityLifecycleEventHandler;
import com.teampulse.habit.service.HabitRetentionCleanup;
import com.teampulse.habit.service.HabitService;
import com.teampulse.habit.service.HabitLifecycleEventWriter;
import com.teampulse.habit.service.HabitOutboxDeliveryService;
import com.teampulse.habit.service.HabitOutboxMessage;
import com.teampulse.habit.service.OutboxDispatchResult;
import com.teampulse.habit.service.SharedHabitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
class HabitApiIntegrationTest {

    private static final String SECRET = "test-only-hs256-secret-at-least-32-bytes-long";
    private static final String ISSUER = "http://teampulse.local/issuer";
    private static final String AUDIENCE = "teampulse-api";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("teampulse_habit")
            .withUsername("teampulse")
            .withPassword("test-password");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("TEAM_PULSE_LOCAL_JWT_SECRET", () -> SECRET);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

        @MockitoBean
        private IdentityAuthorizationClient identityAuthorizationClient;

        @Autowired
        private IdentityLifecycleEventHandler identityLifecycleEventHandler;

        @Autowired
        private SharedHabitService sharedHabitService;

        @Autowired
        private HabitRetentionCleanup retentionCleanup;

        @Autowired
        private HabitOutboxDeliveryService outboxDeliveryService;

                @Autowired
                private HabitService habitService;

        @Autowired
        private com.teampulse.habit.repository.HabitRepository habitRepository;

        @Autowired
        private com.teampulse.habit.repository.HabitShareRepository habitShareRepository;

        @Autowired
        private HabitLifecycleEventWriter lifecycleEventWriter;

        @Autowired
        private PlatformTransactionManager transactionManager;

    @BeforeEach
    void clearDatabase() {
                jdbcTemplate.update("DELETE FROM identity_event_offsets");
                jdbcTemplate.update("DELETE FROM outbox_events");
        jdbcTemplate.update("DELETE FROM habit_create_idempotency");
        jdbcTemplate.update("DELETE FROM habits");
                when(identityAuthorizationClient.authorize(any(), any(), anyCollection())).thenAnswer(invocation -> {
                        @SuppressWarnings("unchecked")
                        List<UUID> owners = ((java.util.Collection<UUID>) invocation.getArgument(2)).stream().distinct().toList();
                        Map<UUID, Long> versions = owners.stream().collect(java.util.stream.Collectors.toMap(id -> id, id -> 7L));
                        Map<UUID, Long> generations = owners.stream()
                                .collect(java.util.stream.Collectors.toMap(id -> id, id -> 1L));
                        return new IdentityAuthorizationResult(true, 7L, versions, generations);
                });
    }

    @Test
    void rejectsMissingMalformedExpiredAndInvalidJwtTokens() {
        UUID employeeId = UUID.randomUUID();
        HttpHeaders unauthenticatedJsonHeaders = new HttpHeaders();
        unauthenticatedJsonHeaders.setContentType(MediaType.APPLICATION_JSON);
        List<HttpMethod> methods = List.of(HttpMethod.GET, HttpMethod.POST, HttpMethod.GET,
                HttpMethod.PATCH, HttpMethod.DELETE);
        List<String> paths = List.of("/v1/habits", "/v1/habits", "/v1/habits/" + UUID.randomUUID(),
                "/v1/habits/" + UUID.randomUUID(), "/v1/habits/" + UUID.randomUUID());
        for (int index = 0; index < methods.size(); index++) {
                        HttpEntity<String> request;
                        if (methods.get(index) == HttpMethod.POST) {
                                request = new HttpEntity<>("{\"title\":\"Goal\",\"activityType\":\"WALKING\",\"cadence\":\"DAILY\"}",
                                                unauthenticatedJsonHeaders);
                        } else if (methods.get(index) == HttpMethod.PATCH) {
                                request = new HttpEntity<>("{\"title\":\"Changed\"}", unauthenticatedJsonHeaders);
                        } else {
                                request = new HttpEntity<>(new HttpHeaders());
                        }
            ResponseEntity<String> unauthenticated = rest.exchange(url(paths.get(index)), methods.get(index),
                    request, String.class);
            assertProblemStatus(unauthenticated, HttpStatus.UNAUTHORIZED);
        }

        ResponseEntity<String> malformed = rest.exchange(url("/v1/habits"), HttpMethod.GET,
                new HttpEntity<>(headers("not.a.jwt")), String.class);
        assertProblemStatus(malformed, HttpStatus.UNAUTHORIZED);

        ResponseEntity<String> expired = rest.exchange(url("/v1/habits"), HttpMethod.GET,
                new HttpEntity<>(headers(token(employeeId, List.of("EMPLOYEE"), SECRET, ISSUER, AUDIENCE,
                        Instant.now().minusSeconds(120), Instant.now().minusSeconds(60)))), String.class);
        assertProblemStatus(expired, HttpStatus.UNAUTHORIZED);

        ResponseEntity<String> wrongIssuer = rest.exchange(url("/v1/habits"), HttpMethod.GET,
                new HttpEntity<>(headers(token(employeeId, List.of("EMPLOYEE"), SECRET,
                        "https://wrong.example", AUDIENCE, Instant.now().minusSeconds(1), Instant.now().plusSeconds(60)))),
                String.class);
        assertProblemStatus(wrongIssuer, HttpStatus.UNAUTHORIZED);

        ResponseEntity<String> wrongAudience = rest.exchange(url("/v1/habits"), HttpMethod.GET,
                new HttpEntity<>(headers(token(employeeId, List.of("EMPLOYEE"), SECRET,
                        ISSUER, "wrong-api", Instant.now().minusSeconds(1), Instant.now().plusSeconds(60)))),
                String.class);
        assertProblemStatus(wrongAudience, HttpStatus.UNAUTHORIZED);

        ResponseEntity<String> wrongSignature = rest.exchange(url("/v1/habits"), HttpMethod.GET,
                new HttpEntity<>(headers(token(employeeId, List.of("EMPLOYEE"), "different-test-secret-that-is-also-long",
                        ISSUER, AUDIENCE, Instant.now().minusSeconds(1), Instant.now().plusSeconds(60)))),
                String.class);
        assertProblemStatus(wrongSignature, HttpStatus.UNAUTHORIZED);
    }

    @Test
    void createsListsAndRetrievesPrivateHabitForOwner() throws Exception {
        UUID owner = UUID.randomUUID();
        ResponseEntity<String> created = create(owner, "  Morning walk  ", "WALKING", "DAILY", null);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL)).isEqualTo("private, no-store");
        assertThat(created.getHeaders().getLocation()).isNotNull();
        JsonNode response = objectMapper.readTree(created.getBody());
        assertThat(response.get("ownerEmployeeId").asText()).isEqualTo(owner.toString());
        assertThat(response.get("title").asText()).isEqualTo("Morning walk");
        assertThat(response.get("visibility").asText()).isEqualTo("PRIVATE");
        assertThat(response.has("createdAt")).isTrue();
        assertThat(response.get("createdAt").asText()).isEqualTo(response.get("updatedAt").asText());

        String habitId = response.get("habitId").asText();
        ResponseEntity<JsonNode> fetched = rest.exchange(url("/v1/habits/" + habitId), HttpMethod.GET,
                new HttpEntity<>(headers(token(owner))), JsonNode.class);
        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody().get("habitId").asText()).isEqualTo(habitId);

        ResponseEntity<List<JsonNode>> collection = rest.exchange(url("/v1/habits"), HttpMethod.GET,
                new HttpEntity<>(headers(token(owner))), new ParameterizedTypeReference<>() { });
        assertThat(collection.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(collection.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL)).isEqualTo("private, no-store");
        assertThat(collection.getBody()).hasSize(1);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM habits WHERE owner_employee_id = ?",
                Integer.class, owner)).isEqualTo(1);
    }

    @Test
    void creationPersistsMinimalHabitCreatedEventWithRequestCorrelationId() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        HttpHeaders requestHeaders = jsonHeaders(token(owner));
        requestHeaders.set("X-Correlation-Id", correlationId.toString());
        ResponseEntity<String> created = rest.exchange(url("/v1/habits"), HttpMethod.POST,
                new HttpEntity<>("{\"title\":\"Private goal\",\"activityType\":\"WALKING\",\"cadence\":\"DAILY\"}",
                        requestHeaders), String.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode createdBody = objectMapper.readTree(created.getBody());
        UUID habitId = UUID.fromString(createdBody.get("habitId").asText());
        UUID outboxEventId = jdbcTemplate.queryForObject("SELECT event_id FROM outbox_events "
                + "WHERE event_type = 'HabitCreated.v1'", UUID.class);
        JsonNode detail = objectMapper.readTree(jdbcTemplate.queryForObject("SELECT payload::text FROM outbox_events "
                + "WHERE event_id = ?", String.class, outboxEventId));
        java.util.Set<String> fields = new java.util.HashSet<>();
        detail.fieldNames().forEachRemaining(fields::add);

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events "
                + "WHERE event_type = 'HabitCreated.v1'", Integer.class)).isEqualTo(1);
        assertThat(detail.path("eventId").asText()).isEqualTo(outboxEventId.toString());
        assertThat(detail.path("eventVersion").asInt()).isEqualTo(1);
        assertThat(detail.path("correlationId").asText()).isEqualTo(correlationId.toString());
        assertThat(detail.path("occurredAt").asText()).isEqualTo(createdBody.get("createdAt").asText());
        assertThat(detail.path("aggregateId").asText()).isEqualTo(habitId.toString());
        assertThat(detail.path("aggregateVersion").asLong()).isEqualTo(1);
        assertThat(detail.path("habitId").asText()).isEqualTo(habitId.toString());
        assertThat(detail.path("ownerEmployeeId").asText()).isEqualTo(owner.toString());
        assertThat(detail.path("sharingScope").asText()).isEqualTo("PRIVATE");
        assertThat(fields).containsExactlyInAnyOrder("eventId", "eventVersion", "correlationId", "occurredAt",
                "aggregateId", "aggregateVersion", "habitId", "ownerEmployeeId", "sharingScope");
        assertThat(detail.toString()).doesNotContain("Private goal", "WALKING", "DAILY");
    }

    @Test
    void habitAndCreatedEventRollBackTogether() {
        UUID owner = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            habitService.create(owner, new CreateHabitRequest("Rollback goal", "WALKING", "DAILY"), null,
                    correlationId);
            throw new IllegalStateException("force rollback");
        })).hasMessage("force rollback");

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM habits", Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events", Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM habit_create_idempotency", Integer.class)).isZero();
    }

    @Test
    void collectionIsScopedToAuthenticatedEmployee() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        create(owner, "Private goal", "WALKING", "DAILY", null);

        ResponseEntity<List<JsonNode>> otherCollection = rest.exchange(url("/v1/habits"), HttpMethod.GET,
                new HttpEntity<>(headers(token(other))), new ParameterizedTypeReference<>() { });
        assertThat(otherCollection.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(otherCollection.getBody()).isEmpty();
    }

    @Test
    void ownerCanPatchAndDeleteButOtherEmployeeGetsNonDisclosingNotFound() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        ResponseEntity<String> created = create(owner, "Stretch", "STRETCHING", "DAILY", null);
        JsonNode original = objectMapper.readTree(created.getBody());
        String habitId = original.get("habitId").asText();

        ResponseEntity<String> otherRead = rest.exchange(url("/v1/habits/" + habitId), HttpMethod.GET,
                new HttpEntity<>(headers(token(other))), String.class);
        assertProblemStatus(otherRead, HttpStatus.NOT_FOUND);

        ResponseEntity<String> nonexistentRead = rest.exchange(url("/v1/habits/" + UUID.randomUUID()),
                HttpMethod.GET, new HttpEntity<>(headers(token(other))), String.class);
        assertProblemStatus(nonexistentRead, HttpStatus.NOT_FOUND);
        JsonNode nonOwnedProblem = objectMapper.readTree(otherRead.getBody());
        JsonNode nonexistentProblem = objectMapper.readTree(nonexistentRead.getBody());
        ((com.fasterxml.jackson.databind.node.ObjectNode) nonOwnedProblem).remove("instance");
        ((com.fasterxml.jackson.databind.node.ObjectNode) nonexistentProblem).remove("instance");
        assertThat(nonOwnedProblem).isEqualTo(nonexistentProblem);

        ResponseEntity<String> otherPatch = rest.exchange(url("/v1/habits/" + habitId), HttpMethod.PATCH,
                new HttpEntity<>("{\"title\":\"stolen\"}", jsonHeaders(token(other))), String.class);
        assertProblemStatus(otherPatch, HttpStatus.NOT_FOUND);

        ResponseEntity<String> otherDelete = rest.exchange(url("/v1/habits/" + habitId), HttpMethod.DELETE,
                new HttpEntity<>(headers(token(other))), String.class);
        assertProblemStatus(otherDelete, HttpStatus.NOT_FOUND);

        ResponseEntity<JsonNode> ownerPatch = rest.exchange(url("/v1/habits/" + habitId), HttpMethod.PATCH,
                new HttpEntity<>("{\"title\":\"  New title  \"}", jsonHeaders(token(owner))), JsonNode.class);
        assertThat(ownerPatch.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ownerPatch.getBody().get("title").asText()).isEqualTo("New title");
        assertThat(ownerPatch.getBody().get("ownerEmployeeId").asText()).isEqualTo(owner.toString());
        assertThat(ownerPatch.getBody().get("createdAt").asText()).isEqualTo(original.get("createdAt").asText());
        assertThat(Instant.parse(ownerPatch.getBody().get("updatedAt").asText()))
                .isAfter(Instant.parse(original.get("updatedAt").asText()));

        ResponseEntity<String> deleted = rest.exchange(url("/v1/habits/" + habitId), HttpMethod.DELETE,
                new HttpEntity<>(headers(token(owner))), String.class);
        assertThat(deleted.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(deleted.getBody()).isNullOrEmpty();

        ResponseEntity<String> afterDelete = rest.exchange(url("/v1/habits/" + habitId), HttpMethod.GET,
                new HttpEntity<>(headers(token(owner))), String.class);
        assertProblemStatus(afterDelete, HttpStatus.NOT_FOUND);
    }

    @Test
        void managerCanShareOnlyOwnHabitWhileAdminRemainsDenied() throws Exception {
        UUID employeeOwner = UUID.randomUUID();
        ResponseEntity<String> employeeHabit = create(employeeOwner, "Private", "WALKING", "DAILY", null);
        String employeeHabitId = objectMapper.readTree(employeeHabit.getBody()).get("habitId").asText();
        UUID manager = UUID.randomUUID();
        String managerToken = token(manager, List.of("MANAGER"));

        ResponseEntity<List<JsonNode>> managerCollection = rest.exchange(url("/v1/habits"), HttpMethod.GET,
                new HttpEntity<>(headers(managerToken)), new ParameterizedTypeReference<>() { });
        assertThat(managerCollection.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(managerCollection.getBody()).isEmpty();

        ResponseEntity<String> managerCreate = rest.exchange(url("/v1/habits"), HttpMethod.POST,
                new HttpEntity<>("{\"title\":\"Manager's own goal\",\"activityType\":\"WALKING\",\"cadence\":\"DAILY\"}",
                        jsonHeaders(managerToken)), String.class);
        assertThat(managerCreate.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode managerHabit = objectMapper.readTree(managerCreate.getBody());
        assertThat(managerHabit.get("ownerEmployeeId").asText()).isEqualTo(manager.toString());

        ResponseEntity<String> managerReadOther = rest.exchange(url("/v1/habits/" + employeeHabitId), HttpMethod.GET,
                new HttpEntity<>(headers(managerToken)), String.class);
        assertProblemStatus(managerReadOther, HttpStatus.NOT_FOUND);

        UUID teamId = UUID.randomUUID();
        String managerWithTeamClaim = token(manager, List.of("MANAGER"), List.of(teamId));
        ResponseEntity<String> managerShare = rest.exchange(url("/v1/habits/" + managerHabit.get("habitId").asText()
                        + "/shares/" + teamId), HttpMethod.PUT,
                new HttpEntity<>("{\"sharedFields\":[\"TITLE\"]}", jsonHeaders(token(manager, List.of("MANAGER"),
                        List.of(teamId)))), String.class);
        assertThat(managerShare.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(jdbcTemplate.queryForObject("SELECT owner_employee_id FROM habits WHERE habit_id = ?",
                UUID.class, UUID.fromString(managerHabit.get("habitId").asText()))).isEqualTo(manager);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM habit_shares WHERE habit_id = ? AND team_id = ?",
                Integer.class, UUID.fromString(managerHabit.get("habitId").asText()), teamId)).isEqualTo(1);

        ResponseEntity<String> managerShareOther = rest.exchange(url("/v1/habits/" + employeeHabitId
                        + "/shares/" + teamId), HttpMethod.PUT,
                new HttpEntity<>("{\"sharedFields\":[\"TITLE\"]}", jsonHeaders(managerWithTeamClaim)), String.class);
        assertProblemStatus(managerShareOther, HttpStatus.NOT_FOUND);

        ResponseEntity<String> managerRevoke = rest.exchange(url("/v1/habits/" + managerHabit.get("habitId").asText()
                        + "/shares/" + teamId), HttpMethod.DELETE,
                new HttpEntity<>(headers(managerWithTeamClaim)), String.class);
        assertThat(managerRevoke.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        String adminToken = token(UUID.randomUUID(), List.of("ADMIN"));
        ResponseEntity<String> adminCollection = rest.exchange(url("/v1/habits"), HttpMethod.GET,
                new HttpEntity<>(headers(adminToken)), String.class);
        assertProblemStatus(adminCollection, HttpStatus.FORBIDDEN);
        ResponseEntity<String> adminCreate = rest.exchange(url("/v1/habits"), HttpMethod.POST,
                new HttpEntity<>("{\"title\":\"Nope\",\"activityType\":\"WALKING\",\"cadence\":\"DAILY\"}",
                        jsonHeaders(adminToken)), String.class);
        assertProblemStatus(adminCreate, HttpStatus.FORBIDDEN);
    }

    @Test
    void employeeSharesTheHabitIdFromTheirOwnedCollectionAndCannotShareAnotherOwnersHabit() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID otherEmployee = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        JsonNode created = objectMapper.readTree(create(owner, "My private goal", "WALKING", "DAILY", null).getBody());
        UUID ownedHabitId = UUID.fromString(created.get("habitId").asText());

        ResponseEntity<String> ownShare = rest.exchange(url("/v1/habits/" + ownedHabitId + "/shares/" + teamId),
                HttpMethod.PUT,
                new HttpEntity<>("{\"sharedFields\":[\"TITLE\"]}",
                        jsonHeaders(token(owner, List.of("EMPLOYEE"), List.of(teamId)))), String.class);
        assertThat(ownShare.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(jdbcTemplate.queryForObject("SELECT habit_id FROM habit_shares WHERE team_id = ?",
                UUID.class, teamId)).isEqualTo(ownedHabitId);

        ResponseEntity<String> otherShare = rest.exchange(url("/v1/habits/" + ownedHabitId + "/shares/" + teamId),
                HttpMethod.PUT,
                new HttpEntity<>("{\"sharedFields\":[\"TITLE\"]}",
                        jsonHeaders(token(otherEmployee, List.of("EMPLOYEE"), List.of(teamId)))), String.class);
        assertProblemStatus(otherShare, HttpStatus.NOT_FOUND);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM habit_shares WHERE team_id = ?",
                Integer.class, teamId)).isEqualTo(1);
    }

    @Test
    void patchLeavesOmittedFieldsUnchangedAndRejectsNullBlankAndUnknownFields() throws Exception {
        UUID owner = UUID.randomUUID();
        ResponseEntity<String> created = create(owner, "Morning walk", "WALKING", "DAILY", null);
        String habitId = objectMapper.readTree(created.getBody()).get("habitId").asText();

        ResponseEntity<JsonNode> partial = rest.exchange(url("/v1/habits/" + habitId), HttpMethod.PATCH,
                new HttpEntity<>("{\"cadence\":\"WEEKDAYS\"}", jsonHeaders(token(owner))), JsonNode.class);
        assertThat(partial.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(partial.getBody().get("title").asText()).isEqualTo("Morning walk");
        assertThat(partial.getBody().get("activityType").asText()).isEqualTo("WALKING");
        assertThat(partial.getBody().get("cadence").asText()).isEqualTo("WEEKDAYS");

        for (String body : List.of("{\"title\":null}", "{\"title\":\"   \"}",
                "{\"unknown\":\"value\"}", "{}")) {
            ResponseEntity<String> rejected = rest.exchange(url("/v1/habits/" + habitId), HttpMethod.PATCH,
                    new HttpEntity<>(body, jsonHeaders(token(owner))), String.class);
            assertProblemStatus(rejected, HttpStatus.BAD_REQUEST);
        }
    }

    @Test
    void validatesRequestAndRejectsOwnershipFields() {
        UUID employee = UUID.randomUUID();
        ResponseEntity<String> invalid = rest.exchange(url("/v1/habits"), HttpMethod.POST,
                new HttpEntity<>("{\"title\":\"   \",\"activityType\":\"WALKING\",\"cadence\":\"DAILY\"}",
                        jsonHeaders(token(employee))), String.class);
        assertProblemStatus(invalid, HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(invalid.getBody()).contains("errors");

        ResponseEntity<String> ownerInjection = rest.exchange(url("/v1/habits"), HttpMethod.POST,
                new HttpEntity<>("{\"title\":\"Goal\",\"activityType\":\"WALKING\",\"cadence\":\"DAILY\",\"ownerEmployeeId\":\""
                        + UUID.randomUUID() + "\"}", jsonHeaders(token(employee))), String.class);
        assertProblemStatus(ownerInjection, HttpStatus.BAD_REQUEST);

        ResponseEntity<String> emptyPatch = rest.exchange(url("/v1/habits/" + UUID.randomUUID()), HttpMethod.PATCH,
                new HttpEntity<>("{}", jsonHeaders(token(employee))), String.class);
        assertProblemStatus(emptyPatch, HttpStatus.BAD_REQUEST);
    }

    @Test
    void nonexistentHabitAndInvalidIdReturnDocumentedErrors() {
        UUID employee = UUID.randomUUID();
        ResponseEntity<String> missing = rest.exchange(url("/v1/habits/" + UUID.randomUUID()), HttpMethod.GET,
                new HttpEntity<>(headers(token(employee))), String.class);
        assertProblemStatus(missing, HttpStatus.NOT_FOUND);
        assertThat(missing.getBody()).contains("Habit not found.");

        ResponseEntity<String> invalidId = rest.exchange(url("/v1/habits/not-a-uuid"), HttpMethod.GET,
                new HttpEntity<>(headers(token(employee))), String.class);
        assertProblemStatus(invalidId, HttpStatus.BAD_REQUEST);
    }

    @Test
    void idempotencyReplaysSameCreateAndRejectsDifferentPayload() throws Exception {
        UUID employee = UUID.randomUUID();
        String key = "request-123";
        ResponseEntity<String> first = create(employee, "Run", "RUNNING", "DAILY", key);
        ResponseEntity<String> replay = create(employee, " Run ", "RUNNING", "DAILY", key);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(objectMapper.readTree(replay.getBody()).get("habitId").asText())
                .isEqualTo(objectMapper.readTree(first.getBody()).get("habitId").asText());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM habits WHERE owner_employee_id = ?",
                Integer.class, employee)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = 'HabitCreated.v1'",
                Integer.class)).isEqualTo(1);

        ResponseEntity<String> conflict = create(employee, "Different", "RUNNING", "DAILY", key);
        assertProblemStatus(conflict, HttpStatus.CONFLICT);
    }

    @Test
    void sharesSelectedFieldsAndRevokesOnlyForOwner() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID viewer = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID requestCorrelationId = UUID.randomUUID();
        JsonNode createdHabit = objectMapper.readTree(create(owner, "Walk", "WALKING", "DAILY", null).getBody());
        UUID habitId = UUID.fromString(createdHabit.get("habitId").asText());

        HttpHeaders grantHeaders = jsonHeaders(token(owner, List.of("EMPLOYEE"), List.of(teamId)));
        grantHeaders.set("X-Correlation-Id", requestCorrelationId.toString());
        ResponseEntity<JsonNode> grant = rest.exchange(url("/v1/habits/" + habitId + "/shares/" + teamId),
                HttpMethod.PUT, new HttpEntity<>("{\"sharedFields\":[\"TITLE\",\"ACTIVITY_TYPE\"]}",
                        grantHeaders), JsonNode.class);
        assertThat(grant.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(grant.getHeaders().getFirst("X-Correlation-Id")).isEqualTo(requestCorrelationId.toString());
        assertThat(grant.getBody().get("sharedFields").size()).isEqualTo(2);
        UUID grantId = UUID.fromString(grant.getBody().get("shareId").asText());
        assertThat(jdbcTemplate.queryForObject("SELECT owner_lifecycle_generation FROM habit_shares WHERE share_id = ?",
                Long.class, grantId)).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events "
                + "WHERE event_type = 'HabitSharingChanged.v1'", Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT payload::text FROM outbox_events "
                + "WHERE event_type = 'HabitSharingChanged.v1'", String.class)).doesNotContain("Walk", "WALKING");
        assertThat(jdbcTemplate.queryForObject("SELECT payload->>'correlationId' FROM outbox_events "
                + "WHERE event_type = 'HabitSharingChanged.v1'", String.class))
                .isEqualTo(requestCorrelationId.toString());

        ResponseEntity<String> identicalGrant = rest.exchange(url("/v1/habits/" + habitId + "/shares/" + teamId),
                HttpMethod.PUT, new HttpEntity<>("{\"sharedFields\":[\"TITLE\",\"ACTIVITY_TYPE\"]}",
                        jsonHeaders(token(owner, List.of("EMPLOYEE"), List.of(teamId)))), String.class);
        assertThat(identicalGrant.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(UUID.fromString(identicalGrant.getHeaders().getFirst("X-Correlation-Id"))).isNotNull();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events "
                + "WHERE event_type = 'HabitSharingChanged.v1'", Integer.class)).isEqualTo(1);

        ResponseEntity<JsonNode> shared = rest.exchange(url("/v1/teams/" + teamId + "/shared-habits/" + habitId),
                HttpMethod.GET, new HttpEntity<>(headers(token(viewer, List.of("EMPLOYEE"), List.of(teamId)))),
                JsonNode.class);
        assertThat(shared.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(shared.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL)).isEqualTo("private, no-store");
        assertThat(shared.getBody().get("title").asText()).isEqualTo("Walk");
        assertThat(shared.getBody().get("activityType").asText()).isEqualTo("WALKING");
        assertThat(shared.getBody().has("cadence")).isFalse();
        assertThat(shared.getBody().has("ownerEmployeeId")).isFalse();

        UUID manager = UUID.randomUUID();
        ResponseEntity<JsonNode> managerShared = rest.exchange(url("/v1/teams/" + teamId
                        + "/shared-habits/" + habitId), HttpMethod.GET,
                new HttpEntity<>(headers(token(manager, List.of("MANAGER"), List.of(teamId)))), JsonNode.class);
        assertThat(managerShared.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(managerShared.getBody().get("title").asText()).isEqualTo("Walk");
        assertThat(managerShared.getBody().has("cadence")).isFalse();

        ResponseEntity<JsonNode> collection = rest.exchange(url("/v1/teams/" + teamId + "/shared-habits"),
                HttpMethod.GET, new HttpEntity<>(headers(token(viewer, List.of("EMPLOYEE"), List.of(teamId)))),
                JsonNode.class);
        assertThat(collection.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(collection.getBody().get("items")).hasSize(1);

        ResponseEntity<String> updatedGrant = rest.exchange(url("/v1/habits/" + habitId + "/shares/" + teamId),
                HttpMethod.PUT, new HttpEntity<>("{\"sharedFields\":[\"TITLE\",\"CADENCE\"]}",
                        jsonHeaders(token(owner, List.of("EMPLOYEE"), List.of(teamId)))), String.class);
        assertThat(updatedGrant.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(jdbcTemplate.queryForObject("SELECT owner_lifecycle_generation FROM habit_shares WHERE share_id = ?",
                Long.class, grantId)).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events "
                + "WHERE event_type = 'HabitSharingChanged.v1'", Integer.class)).isEqualTo(2);

        ResponseEntity<JsonNode> ownerView = rest.exchange(url("/v1/habits/" + habitId), HttpMethod.GET,
                new HttpEntity<>(headers(token(owner))), JsonNode.class);
        assertThat(ownerView.getBody().get("visibility").asText()).isEqualTo("TEAM_SHARED");

        ResponseEntity<String> nonOwnerRevoke = rest.exchange(url("/v1/habits/" + habitId + "/shares/" + teamId),
                HttpMethod.DELETE, new HttpEntity<>(headers(token(viewer))), String.class);
        assertProblemStatus(nonOwnerRevoke, HttpStatus.NOT_FOUND);

        ResponseEntity<String> revoked = rest.exchange(url("/v1/habits/" + habitId + "/shares/" + teamId),
                HttpMethod.DELETE, new HttpEntity<>(headers(token(owner))), String.class);
        assertThat(revoked.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        ResponseEntity<String> afterRevoke = rest.exchange(url("/v1/teams/" + teamId
                        + "/shared-habits/" + habitId), HttpMethod.GET,
                new HttpEntity<>(headers(token(viewer, List.of("EMPLOYEE"), List.of(teamId)))), String.class);
        assertProblemStatus(afterRevoke, HttpStatus.NOT_FOUND);
    }

        @Test
        void duplicateShareFieldsAreRejectedWithoutPersistingGrantOrEvent() throws Exception {
                UUID owner = UUID.randomUUID();
                UUID teamId = UUID.randomUUID();
                UUID habitId = createHabit(owner);
                ResponseEntity<String> duplicate = rest.exchange(url("/v1/habits/" + habitId + "/shares/" + teamId),
                                HttpMethod.PUT, new HttpEntity<>("{\"sharedFields\":[\"TITLE\",\"TITLE\"]}",
                                                jsonHeaders(token(owner, List.of("EMPLOYEE"), List.of(teamId)))), String.class);

                assertProblemStatus(duplicate, HttpStatus.BAD_REQUEST);
                assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM habit_shares", Integer.class)).isZero();
                assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events "
                                + "WHERE event_type = 'HabitSharingChanged.v1'", Integer.class)).isZero();
        }

    @Test
    void sharedReadsFailClosedForIdentityDenialMissingOwnerOrOutage() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID viewer = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        JsonNode createdHabit = objectMapper.readTree(create(owner, "Private", "WALKING", "DAILY", null).getBody());
        UUID habitId = UUID.fromString(createdHabit.get("habitId").asText());
        rest.exchange(url("/v1/habits/" + habitId + "/shares/" + teamId), HttpMethod.PUT,
                new HttpEntity<>("{\"sharedFields\":[\"TITLE\"]}",
                        jsonHeaders(token(owner, List.of("EMPLOYEE"), List.of(teamId)))), String.class);

        when(identityAuthorizationClient.authorize(eq(teamId), eq(viewer), anyCollection()))
                .thenReturn(new IdentityAuthorizationResult(false, null, Map.of()));
        ResponseEntity<String> viewerDenied = rest.exchange(url("/v1/teams/" + teamId
                        + "/shared-habits/" + habitId), HttpMethod.GET,
                new HttpEntity<>(headers(token(viewer, List.of("EMPLOYEE"), List.of(teamId)))), String.class);
        assertProblemStatus(viewerDenied, HttpStatus.NOT_FOUND);

        when(identityAuthorizationClient.authorize(eq(teamId), eq(viewer), anyCollection()))
                .thenReturn(new IdentityAuthorizationResult(true, 2L, Map.of()));
        ResponseEntity<String> ownerOmitted = rest.exchange(url("/v1/teams/" + teamId
                        + "/shared-habits/" + habitId), HttpMethod.GET,
                new HttpEntity<>(headers(token(viewer, List.of("EMPLOYEE"), List.of(teamId)))), String.class);
        assertProblemStatus(ownerOmitted, HttpStatus.NOT_FOUND);

        when(identityAuthorizationClient.authorize(eq(teamId), eq(viewer), anyCollection()))
                .thenReturn(new IdentityAuthorizationResult(true, 2L, Map.of(owner, 8L)));
        ResponseEntity<String> staleOwnerVersion = rest.exchange(url("/v1/teams/" + teamId
                        + "/shared-habits/" + habitId), HttpMethod.GET,
                new HttpEntity<>(headers(token(viewer, List.of("EMPLOYEE"), List.of(teamId)))), String.class);
        assertProblemStatus(staleOwnerVersion, HttpStatus.NOT_FOUND);

        when(identityAuthorizationClient.authorize(eq(teamId), eq(viewer), anyCollection()))
                .thenThrow(new IdentityUnavailableException());
        ResponseEntity<String> unavailable = rest.exchange(url("/v1/teams/" + teamId
                        + "/shared-habits/" + habitId), HttpMethod.GET,
                new HttpEntity<>(headers(token(viewer, List.of("EMPLOYEE"), List.of(teamId)))), String.class);
        assertProblemStatus(unavailable, HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void membershipRemovalRevokesOnlyMatchingOlderGrantAndDuplicateIsHarmless() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID viewer = UUID.randomUUID();
        UUID removedTeam = UUID.randomUUID();
        UUID otherTeam = UUID.randomUUID();
        UUID habitId = createHabit(owner);
        UUID removedShareId = shareViaApi(owner, habitId, removedTeam, List.of(removedTeam));
        UUID otherShareId = shareViaApi(owner, habitId, otherTeam, List.of(otherTeam));
        UUID eventId = UUID.randomUUID();
        TeamMembershipChangedEvent removed = new TeamMembershipChangedEvent(eventId, UUID.randomUUID(), owner, removedTeam,
                TeamMembershipChangedEvent.Change.REMOVED, 8L);

        identityLifecycleEventHandler.handle(removed);
        identityLifecycleEventHandler.handle(removed);

        assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NOT NULL FROM habit_shares WHERE share_id = ?",
                Boolean.class, removedShareId)).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NULL FROM habit_shares WHERE share_id = ?",
                Boolean.class, otherShareId)).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events "
                + "WHERE event_type = 'HabitSharingChanged.v1' AND payload->>'change' = 'REVOKED'", Integer.class))
                .isEqualTo(1);

        ResponseEntity<String> denied = sharedRead(viewer, removedTeam, habitId);
        assertProblemStatus(denied, HttpStatus.NOT_FOUND);
        assertThat(sharedRead(viewer, otherTeam, habitId).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void deactivationWithMatchingGenerationRevokesGrantAndWritesOneAuditEvent() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID habitId = createHabit(owner);
        UUID shareId = shareViaApi(owner, habitId, teamId, List.of(teamId));
        EmployeeDeactivatedEvent event = new EmployeeDeactivatedEvent(UUID.randomUUID(), UUID.randomUUID(), owner,
                Instant.now(), 1L);

        identityLifecycleEventHandler.handle(event);
        identityLifecycleEventHandler.handle(event);

        assertThat(jdbcTemplate.queryForObject("SELECT owner_lifecycle_generation FROM habit_shares WHERE share_id = ?",
                Long.class, shareId)).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NOT NULL FROM habit_shares WHERE share_id = ?",
                Boolean.class, shareId)).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events "
                + "WHERE event_type = 'HabitSharingChanged.v1' AND payload->>'change' = 'REVOKED'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void staleDeactivationGenerationCannotRevokeNewerGenerationGrant() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID habitId = createHabit(owner);
        when(identityAuthorizationClient.authorize(eq(teamId), eq(owner), anyCollection()))
                .thenReturn(new IdentityAuthorizationResult(true, 9L, Map.of(owner, 9L), Map.of(owner, 2L)));
        UUID shareId = shareViaApi(owner, habitId, teamId, List.of(teamId));
        identityLifecycleEventHandler.handle(new EmployeeDeactivatedEvent(UUID.randomUUID(), UUID.randomUUID(), owner,
                Instant.now(), 1L));

        assertThat(jdbcTemplate.queryForObject("SELECT owner_lifecycle_generation FROM habit_shares WHERE share_id = ?",
                Long.class, shareId)).isEqualTo(2L);
        assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NULL FROM habit_shares WHERE share_id = ?",
                Boolean.class, shareId)).isTrue();
    }

    @Test
    void delayedOldDeactivationAfterReactivationLeavesNewGenerationShareActive() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID oldTeam = UUID.randomUUID();
        UUID newTeam = UUID.randomUUID();
        UUID oldShareHabit = createHabit(owner);
        UUID newShareHabit = createHabit(owner);
        UUID oldShare = shareViaApi(owner, oldShareHabit, oldTeam, List.of(oldTeam));
        when(identityAuthorizationClient.authorize(eq(newTeam), eq(owner), anyCollection()))
                .thenReturn(new IdentityAuthorizationResult(true, 9L, Map.of(owner, 9L), Map.of(owner, 2L)));
        UUID newShare = shareViaApi(owner, newShareHabit, newTeam, List.of(newTeam));

        identityLifecycleEventHandler.handle(new EmployeeDeactivatedEvent(UUID.randomUUID(), UUID.randomUUID(), owner,
                Instant.now(), 1L));

        assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NOT NULL FROM habit_shares WHERE share_id = ?",
                Boolean.class, oldShare)).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT owner_lifecycle_generation FROM habit_shares WHERE share_id = ?",
                Long.class, newShare)).isEqualTo(2L);
        assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NULL FROM habit_shares WHERE share_id = ?",
                Boolean.class, newShare)).isTrue();
    }

    @Test
    void deactivationWithoutValidGenerationFailsClosedWithoutMutatingGrants() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID habitId = createHabit(owner);
        UUID shareId = shareViaApi(owner, habitId, teamId, List.of(teamId));

        assertThatThrownBy(() -> identityLifecycleEventHandler.handle(new EmployeeDeactivatedEvent(
                UUID.randomUUID(), UUID.randomUUID(), owner, Instant.now(), null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("lifecycleGeneration");
        assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NULL FROM habit_shares WHERE share_id = ?",
                Boolean.class, shareId)).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM identity_event_offsets WHERE aggregate_type = 'EMPLOYEE'",
                Integer.class)).isZero();
    }

    @Test
    void deactivationOffsetGrantAndAuditChangesRollbackTogether() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID habitId = createHabit(owner);
        UUID shareId = shareViaApi(owner, habitId, teamId, List.of(teamId));
        int outboxBefore = jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            identityLifecycleEventHandler.handle(new EmployeeDeactivatedEvent(UUID.randomUUID(), UUID.randomUUID(),
                    owner, Instant.now(), 1L));
            throw new IllegalStateException("force lifecycle rollback");
        })).hasMessage("force lifecycle rollback");

        assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NULL FROM habit_shares WHERE share_id = ?",
                Boolean.class, shareId)).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM identity_event_offsets "
                + "WHERE aggregate_type = 'EMPLOYEE'", Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events", Integer.class))
                .isEqualTo(outboxBefore);
    }

    @Test
    void shareCreationFailsClosedWhenIdentityOmitsLifecycleGeneration() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID habitId = createHabit(owner);
        when(identityAuthorizationClient.authorize(eq(teamId), eq(owner), anyCollection()))
                .thenReturn(new IdentityAuthorizationResult(true, 7L, Map.of(owner, 7L)));

        ResponseEntity<String> response = rest.exchange(url("/v1/habits/" + habitId + "/shares/" + teamId),
                HttpMethod.PUT, new HttpEntity<>("{\"sharedFields\":[\"TITLE\"]}",
                        jsonHeaders(token(owner, List.of("EMPLOYEE"), List.of(teamId)))), String.class);

        assertProblemStatus(response, HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM habit_shares", Integer.class)).isZero();
    }

    @Test
    void staleGrantDoesNotBlockReshareAndNewGrantStoresCurrentVersion() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID habitId = createHabit(owner);
        UUID oldShareId = shareViaApi(owner, habitId, teamId, List.of(teamId));
        when(identityAuthorizationClient.authorize(eq(teamId), eq(owner), anyCollection()))
                .thenReturn(new IdentityAuthorizationResult(true, 9L, Map.of(owner, 9L), Map.of(owner, 1L)));

        ResponseEntity<JsonNode> response = rest.exchange(url("/v1/habits/" + habitId + "/shares/" + teamId),
                HttpMethod.PUT, new HttpEntity<>("{\"sharedFields\":[\"TITLE\"]}",
                        jsonHeaders(token(owner, List.of("EMPLOYEE"), List.of(teamId)))), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID newShareId = UUID.fromString(response.getBody().get("shareId").asText());
        assertThat(newShareId).isNotEqualTo(oldShareId);
        assertThat(jdbcTemplate.queryForObject("SELECT owner_membership_version FROM habit_shares WHERE share_id = ?",
                Long.class, newShareId)).isEqualTo(9L);
        assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NOT NULL FROM habit_shares WHERE share_id = ?",
                Boolean.class, oldShareId)).isTrue();
    }

    @Test
    void outOfOrderRemovalCannotRevokeGrantForLaterMembershipVersion() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID habitId = createHabit(owner);
        UUID initialShare = shareViaApi(owner, habitId, teamId, List.of(teamId));
        identityLifecycleEventHandler.handle(new TeamMembershipChangedEvent(UUID.randomUUID(), UUID.randomUUID(), owner, teamId,
                TeamMembershipChangedEvent.Change.REMOVED, 8L));
        identityLifecycleEventHandler.handle(new TeamMembershipChangedEvent(UUID.randomUUID(), UUID.randomUUID(), owner, teamId,
                TeamMembershipChangedEvent.Change.ADDED, 9L));
        when(identityAuthorizationClient.authorize(eq(teamId), eq(owner), anyCollection()))
                .thenReturn(new IdentityAuthorizationResult(true, 9L, Map.of(owner, 9L), Map.of(owner, 1L)));
        UUID newShare = UUID.fromString(rest.exchange(url("/v1/habits/" + habitId + "/shares/" + teamId),
                HttpMethod.PUT, new HttpEntity<>("{\"sharedFields\":[\"TITLE\"]}",
                        jsonHeaders(token(owner, List.of("EMPLOYEE"), List.of(teamId)))), JsonNode.class)
                .getBody().get("shareId").asText());

        identityLifecycleEventHandler.handle(new TeamMembershipChangedEvent(UUID.randomUUID(), UUID.randomUUID(), owner, teamId,
                TeamMembershipChangedEvent.Change.REMOVED, 8L));

        assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NOT NULL FROM habit_shares WHERE share_id = ?",
                Boolean.class, initialShare)).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NULL FROM habit_shares WHERE share_id = ?",
                Boolean.class, newShare)).isTrue();
    }

    @Test
    void concurrentRemovalCleanupAndReshareLeaveOnlyCurrentMembershipGrantActive() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID habitId = createHabit(owner);
        UUID oldShareId = shareViaApi(owner, habitId, teamId, List.of(teamId));
        CountDownLatch shareReachedIdentity = new CountDownLatch(1);
        CountDownLatch allowShareToContinue = new CountDownLatch(1);
        doAnswer(invocation -> {
            shareReachedIdentity.countDown();
            if (!allowShareToContinue.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting to release re-share authorization.");
            }
            return new IdentityAuthorizationResult(true, 9L, Map.of(owner, 9L), Map.of(owner, 1L));
        }).when(identityAuthorizationClient).authorize(eq(teamId), eq(owner), anyCollection());

        try (var executor = Executors.newFixedThreadPool(2)) {
            var shareFuture = executor.submit(() -> sharedHabitService.share(owner, habitId, teamId,
                    new ShareHabitRequest(List.of(SharedHabitField.TITLE))));
            assertThat(shareReachedIdentity.await(5, TimeUnit.SECONDS)).isTrue();
            var cleanupFuture = executor.submit(() -> identityLifecycleEventHandler.handle(
                    new TeamMembershipChangedEvent(UUID.randomUUID(), UUID.randomUUID(), owner, teamId,
                            TeamMembershipChangedEvent.Change.REMOVED, 8L)));
            allowShareToContinue.countDown();
            var result = shareFuture.get(5, TimeUnit.SECONDS);
            cleanupFuture.get(5, TimeUnit.SECONDS);

            assertThat(result.created()).isTrue();
            assertThat(result.response().shareId()).isNotEqualTo(oldShareId);
            assertThat(jdbcTemplate.queryForObject("SELECT owner_membership_version FROM habit_shares WHERE share_id = ?",
                    Long.class, result.response().shareId())).isEqualTo(9L);
            assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NULL FROM habit_shares WHERE share_id = ?",
                    Boolean.class, result.response().shareId())).isTrue();
        }
    }

    @Test
    void outboxRollbackLeavesNeitherShareNorLifecycleEvent() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID habitId = createHabit(owner);
        int outboxBefore = jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        try {
                        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                                var habit = habitRepository.findById(habitId).orElseThrow();
                                var share = habitShareRepository.save(new HabitShare(UUID.randomUUID(), habit, teamId,
                                        7L, 1L, java.util.Set.of(SharedHabitField.TITLE), Instant.now()));
                                lifecycleEventWriter.sharingChanged(share, "SHARED", List.of(SharedHabitField.TITLE),
                                                Instant.now(), UUID.randomUUID());
                                throw new IllegalStateException("force rollback");
                        });
                } catch (IllegalStateException expected) {
                        assertThat(expected).hasMessage("force rollback");
        }
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM habit_shares WHERE habit_id = ?",
                Integer.class, habitId)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events", Integer.class)).isEqualTo(outboxBefore);
    }

    @Test
    void outboxReadyQueryPublishesPersistedEventWithStableIdAndMarksAcknowledgement() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID habitId = createHabit(owner);
        shareViaApi(owner, habitId, teamId, List.of(teamId));
        UUID storedEventId = jdbcTemplate.queryForObject("SELECT event_id FROM outbox_events "
                + "WHERE event_type = 'HabitSharingChanged.v1'", UUID.class);
        java.util.concurrent.atomic.AtomicReference<HabitOutboxMessage> sent = new java.util.concurrent.atomic.AtomicReference<>();

        assertThat(outboxDeliveryService.dispatchNext(sent::set)).isEqualTo(OutboxDispatchResult.PUBLISHED);
        assertThat(sent.get().eventType()).isEqualTo("HabitCreated.v1");
        assertThat(outboxDeliveryService.dispatchNext(sent::set)).isEqualTo(OutboxDispatchResult.PUBLISHED);
        assertThat(sent.get().eventId()).isEqualTo(storedEventId);
        assertThat(jdbcTemplate.queryForObject("SELECT published_at IS NOT NULL FROM outbox_events WHERE event_id = ?",
                Boolean.class, storedEventId)).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT attempt_count FROM outbox_events WHERE event_id = ?",
                Integer.class, storedEventId)).isEqualTo(1);
    }

    @Test
    void paginationContinuesAfterConcurrentHabitUpdateUsingImmutableShareSequence() {
        UUID owner = UUID.randomUUID();
        UUID viewer = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        List<UUID> habitIds = new java.util.ArrayList<>();
        for (int index = 0; index < 101; index++) {
            UUID habitId = UUID.randomUUID();
            var habit = habitRepository.saveAndFlush(new com.teampulse.habit.domain.Habit(habitId, owner,
                    "Page goal " + index, "WALKING", "DAILY", Instant.now().minusSeconds(1_000L - index)));
            habitIds.add(habitId);
            sharedHabitService.share(owner, habit.getHabitId(), teamId,
                    new ShareHabitRequest(List.of(SharedHabitField.TITLE)), UUID.randomUUID());
        }

        var firstPage = sharedHabitService.list(viewer, teamId, 100, null);
        assertThat(firstPage.items()).hasSize(100);
        assertThat(firstPage.nextCursor()).isNotBlank();
        UUID notYetReturned = habitIds.get(100);
        jdbcTemplate.update("UPDATE habits SET updated_at = now() + interval '1 day' WHERE habit_id = ?",
                notYetReturned);

        var secondPage = sharedHabitService.list(viewer, teamId, 100, firstPage.nextCursor());

        assertThat(secondPage.items()).hasSize(1);
        assertThat(secondPage.items().getFirst().habitId()).isEqualTo(notYetReturned);
        assertThat(secondPage.nextCursor()).isNull();
    }

    @Test
        void populatedV1DatabaseMigratesThroughV6AndBackfillsLegacyShareGeneration() {
        String schema = "migration_" + UUID.randomUUID().toString().replace("-", "");
        jdbcTemplate.execute("CREATE SCHEMA " + schema);
        try {
            Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                    .schemas(schema).defaultSchema(schema).locations("classpath:db/migration")
                    .target(MigrationVersion.fromVersion("1")).load().migrate();
            DriverManagerDataSource dataSource = new DriverManagerDataSource(
                    POSTGRES.getJdbcUrl() + "&currentSchema=" + schema, POSTGRES.getUsername(), POSTGRES.getPassword());
            JdbcTemplate legacy = new JdbcTemplate(dataSource);
            UUID habitId = UUID.randomUUID();
            UUID ownerId = UUID.randomUUID();
            legacy.update("INSERT INTO habits (habit_id, owner_employee_id, title, activity_type, cadence, visibility, "
                            + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, 'PRIVATE', now(), now())",
                    habitId, ownerId, "Existing private", "WALKING", "DAILY");

            Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                    .schemas(schema).defaultSchema(schema).locations("classpath:db/migration")
                    .target(MigrationVersion.fromVersion("5")).load().migrate();
            UUID legacyShareId = UUID.randomUUID();
            legacy.update("INSERT INTO habit_shares (share_id, habit_id, team_id, owner_membership_version, "
                            + "granted_at, updated_at, revoked_at) VALUES (?, ?, ?, 1, now(), now(), now())",
                    legacyShareId, habitId, UUID.randomUUID());

            Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                    .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load().migrate();

            assertThat(legacy.queryForObject("SELECT owner_employee_id FROM habits WHERE habit_id = ?",
                    UUID.class, habitId)).isEqualTo(ownerId);
            assertThat(legacy.queryForObject("SELECT title FROM habits WHERE habit_id = ?", String.class, habitId))
                    .isEqualTo("Existing private");
            assertThat(legacy.queryForObject("SELECT aggregate_version FROM habits WHERE habit_id = ?",
                    Long.class, habitId)).isEqualTo(1L);
            assertThat(legacy.queryForObject("SELECT owner_lifecycle_generation FROM habit_shares WHERE share_id = ?",
                    Long.class, legacyShareId)).isNull();
            assertThat(legacy.queryForObject("SELECT count(*) FROM information_schema.columns "
                            + "WHERE table_schema = ? AND table_name = 'habits' AND column_name = 'visibility'",
                    Integer.class, schema)).isZero();
            assertThat(legacy.queryForObject("SELECT count(*) FROM information_schema.columns "
                            + "WHERE table_schema = ? AND table_name = 'outbox_events' AND column_name = 'attempt_count'",
                    Integer.class, schema)).isEqualTo(1);
            assertThat(legacy.queryForObject("SELECT count(*) FROM information_schema.columns "
                            + "WHERE table_schema = ? AND table_name = 'habit_shares' AND column_name = 'share_sequence'",
                    Integer.class, schema)).isEqualTo(1);
        } finally {
            jdbcTemplate.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @Test
    void retentionPurgesExpiredPublishedAndTerminalMetadataButKeepsPendingAndActiveGrant() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID habitId = createHabit(owner);
        UUID oldShare = shareViaApi(owner, habitId, teamId, List.of(teamId));
        rest.exchange(url("/v1/habits/" + habitId + "/shares/" + teamId), HttpMethod.DELETE,
                new HttpEntity<>(headers(token(owner))), String.class);
        UUID activeShare = shareViaApi(owner, habitId, teamId, List.of(teamId));
        jdbcTemplate.update("UPDATE habit_shares SET revoked_at = now() - interval '91 days' WHERE share_id = ?", oldShare);
        jdbcTemplate.update("UPDATE outbox_events SET occurred_at = now() - interval '91 days', "
                + "published_at = now() - interval '90 days'");
        UUID pendingEventId = jdbcTemplate.queryForObject("SELECT event_id FROM outbox_events "
                + "WHERE published_at IS NOT NULL ORDER BY aggregate_version DESC LIMIT 1", UUID.class);
        jdbcTemplate.update("UPDATE outbox_events SET published_at = NULL WHERE event_id = ?", pendingEventId);
        UUID terminalEventId = jdbcTemplate.queryForObject("SELECT event_id FROM outbox_events "
                + "WHERE published_at IS NOT NULL ORDER BY aggregate_version ASC LIMIT 1", UUID.class);
        jdbcTemplate.update("UPDATE outbox_events SET published_at = NULL, terminal_failure_at = now() - interval '90 days' "
                + "WHERE event_id = ?", terminalEventId);

        retentionCleanup.purgeExpiredMetadata();

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM habit_shares WHERE share_id = ?", Integer.class,
                oldShare)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT revoked_at IS NULL FROM habit_shares WHERE share_id = ?",
                Boolean.class, activeShare)).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events WHERE event_id = ?", Integer.class,
                pendingEventId)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events WHERE event_id = ?", Integer.class,
                terminalEventId)).isZero();
    }

    private UUID createHabit(UUID owner) throws Exception {
        JsonNode response = objectMapper.readTree(create(owner, "Lifecycle goal", "WALKING", "DAILY", null).getBody());
        return UUID.fromString(response.get("habitId").asText());
    }

    private UUID shareViaApi(UUID owner, UUID habitId, UUID teamId, List<UUID> scopeTeams) throws Exception {
        ResponseEntity<JsonNode> response = rest.exchange(url("/v1/habits/" + habitId + "/shares/" + teamId),
                HttpMethod.PUT, new HttpEntity<>("{\"sharedFields\":[\"TITLE\"]}",
                        jsonHeaders(token(owner, List.of("EMPLOYEE"), scopeTeams))), JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return UUID.fromString(response.getBody().get("shareId").asText());
    }

    private ResponseEntity<String> sharedRead(UUID viewer, UUID teamId, UUID habitId) {
        return rest.exchange(url("/v1/teams/" + teamId + "/shared-habits/" + habitId), HttpMethod.GET,
                new HttpEntity<>(headers(token(viewer, List.of("EMPLOYEE"), List.of(teamId)))), String.class);
    }

    private ResponseEntity<String> create(UUID employee, String title, String activityType,
                                          String cadence, String idempotencyKey) {
        HttpHeaders headers = jsonHeaders(token(employee));
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        String body = "{\"title\":\"" + title + "\",\"activityType\":\"" + activityType
                + "\",\"cadence\":\"" + cadence + "\"}";
        return rest.exchange(url("/v1/habits"), HttpMethod.POST,
                new HttpEntity<>(body, headers), String.class);
    }

    private HttpHeaders headers(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return headers;
    }

    private HttpHeaders jsonHeaders(String token) {
        HttpHeaders headers = headers(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    private String token(UUID employeeId) {
        return token(employeeId, List.of("EMPLOYEE"), List.of());
    }

    private String token(UUID employeeId, List<String> roles, List<UUID> teamIds) {
        return token(employeeId, roles, SECRET, ISSUER, AUDIENCE,
                Instant.now().minusSeconds(1), Instant.now().plusSeconds(300), teamIds);
    }

    private String token(UUID employeeId, List<String> roles) {
        return token(employeeId, roles, SECRET, ISSUER, AUDIENCE,
                Instant.now().minusSeconds(1), Instant.now().plusSeconds(300), List.of());
    }

    private String token(UUID employeeId, List<String> roles, String secret, String issuer,
                         String audience, Instant issuedAt, Instant expiresAt) {
        return token(employeeId, roles, secret, issuer, audience, issuedAt, expiresAt, List.of());
    }

    private String token(UUID employeeId, List<String> roles, String secret, String issuer,
                         String audience, Instant issuedAt, Instant expiresAt, List<UUID> teamIds) {
        OctetSequenceKey key = new OctetSequenceKey.Builder(secret.getBytes(StandardCharsets.UTF_8))
                .keyID("integration-test-key")
                .algorithm(JWSAlgorithm.HS256)
                .build();
        JWKSource<SecurityContext> keySource = (selector, context) -> selector.select(new JWKSet(key));
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(keySource);
        Instant notBefore = issuedAt.minusSeconds(1);
        var claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("synthetic:" + employeeId)
                .audience(List.of(audience))
                .issuedAt(issuedAt)
                .notBefore(notBefore)
                .expiresAt(expiresAt)
                .id(UUID.randomUUID().toString())
                .claim("employee_id", employeeId.toString())
                .claim("roles", roles);
        if (!teamIds.isEmpty()) {
            claims.claim("team_ids", teamIds.stream().map(UUID::toString).toList());
        }
        JwtClaimsSet builtClaims = claims.build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).keyId("integration-test-key").build();
        return encoder.encode(JwtEncoderParameters.from(header, builtClaims)).getTokenValue();
    }

    private void assertProblemStatus(ResponseEntity<String> response, HttpStatus status) {
                assertThat(response.getStatusCode()).as("Problem response: %s", response.getBody()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL)).isEqualTo("private, no-store");
    }

    private String url(String path) {
        return "http://localhost:" + port + path;
    }
}

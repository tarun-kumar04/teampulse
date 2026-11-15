# TeamPulse Habit Service

The Habit Service owns private habit records and explicit team sharing. An Employee or Manager can act only on owned records; Admin is denied; only an Employee role can grant or revoke a share.

## Technology and data

- Java 21, Spring Boot 3.5, Spring Security
- PostgreSQL 16 database `teampulse_habit`, local host port `5432`
- JPA with `ddl-auto: validate` and Flyway migrations `V1`–`V6`
- Transactional outbox for habit lifecycle/sharing events

The service does not write another service's database.

## Local run

```sh
cp .env.example .env
set -a
source .env
set +a
docker compose up -d postgres
SPRING_PROFILES_ACTIVE=local mvn spring-boot:run
```

The local API port is `8082` when started by the repository script. The Compose service binds PostgreSQL to `127.0.0.1:5432`.

A profile-gated local token utility is available:

```sh
SPRING_PROFILES_ACTIVE=local python3 scripts/generate-local-token.py <employee-uuid> --team-id <team-uuid>
```

It supports local synthetic tokens only. Keep printed tokens out of logs and source control.

## APIs

- `POST /v1/habits` — create an owned private habit.
- `GET /v1/habits` — list the caller's habits.
- `GET /v1/habits/{habitId}` — get an owned habit.
- `PATCH /v1/habits/{habitId}` — update `title`, `activityType`, or `cadence`.
- `DELETE /v1/habits/{habitId}` — hard-delete an owned habit.
- `PUT /v1/habits/{habitId}/shares/{teamId}` — grant/update explicitly selected shared fields.
- `DELETE /v1/habits/{habitId}/shares/{teamId}` — revoke the team share.
- `GET /v1/teams/{teamId}/shared-habits` — list currently authorized shared habit fields.
- `GET /v1/teams/{teamId}/shared-habits/{habitId}` — read one currently authorized share.

Habit responses use `Cache-Control: private, no-store`. Ownership comes from the signed `employee_id` claim, never a request owner field.

## Sharing authorization

Live Identity authorization is required for team shared reads in deployed profiles. Local/test profiles use `TEAM_PULSE_LOCAL_MEMBERSHIPS` synthetic mappings.

A grant stores the owner's lifecycle generation and team membership version. Identity authorization must provide a positive owner lifecycle generation. If the current Identity response lacks this field, grant creation fails closed with `503`; existing legacy `NULL` grants remain subject to live authorization but cannot safely be cleaned solely by lifecycle events.

Manager team access is membership-based and field-limited. Admin has no personal habit or team-sharing access.

## Events and outbox

`HabitCreated.v1`, `HabitSharingChanged.v1`, and `HabitDeleted.v1` are written transactionally to the outbox. Payloads contain the owner/share envelope but do not include private habit content. EventBridge publishing is disabled by default and is enabled only with `TEAMPULSE_EVENTBRIDGE_ENABLED=true` plus the reviewed bus and region settings.

Live Identity member authorization, share-generation records, and outbox delivery protect stale lifecycle/share state. EventBridge rules, consumers, retry/DLQ infrastructure, and Lambda routes are not deployed by this repository.

## JWT and configuration

Local validation uses `TEAM_PULSE_LOCAL_JWT_SECRET` and the required local issuer/audience. Outside local/test profiles, configure `TEAM_PULSE_JWT_ISSUER`, `TEAM_PULSE_API_AUDIENCE`, and `TEAM_PULSE_JWT_SECRET` with at least 32 bytes.

Deployed Identity authorization requires HTTPS `TEAM_PULSE_IDENTITY_BASE_URL` and `TEAM_PULSE_IDENTITY_WORKLOAD_TOKEN`. Network, configuration, or malformed authorization failures fail closed.

EventBridge variables include `TEAMPULSE_EVENTBRIDGE_ENABLED`, `TEAMPULSE_EVENTBRIDGE_BUS_NAME`, `TEAMPULSE_EVENTBRIDGE_REGION` or `AWS_REGION`, `TEAMPULSE_EVENTBRIDGE_PUBLISH_DELAY`, and `TEAMPULSE_EVENTBRIDGE_BATCH_SIZE`.

## OpenAPI / Swagger

With the local service running on port `8082`:

- Swagger UI: `http://localhost:8082/swagger-ui/index.html`
- OpenAPI JSON: `http://localhost:8082/v3/api-docs`
- OpenAPI YAML: `http://localhost:8082/v3/api-docs.yaml`

The UI describes Bearer JWT authentication. Only the documentation resources are public; habit and team-share operations retain their existing authorization checks.

## Tests

```sh
mvn clean verify
```

Tests cover JWT validation, ownership, CRUD, idempotency, validation, sharing, lifecycle generations, and PostgreSQL persistence. PostgreSQL Testcontainers suites skip if Docker is unavailable.

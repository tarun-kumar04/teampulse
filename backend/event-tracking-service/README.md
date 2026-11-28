# TeamPulse Event Tracking Service

Event Tracking owns employee-private activity completions and streak projections. It is a Java 21/Spring Boot 3.5 service backed by PostgreSQL and does not read another service's database.

## Local run

```sh
export POSTGRES_PASSWORD='local-only-change-me'
export SPRING_DATASOURCE_PASSWORD="$POSTGRES_PASSWORD"
export SPRING_PROFILES_ACTIVE=local
export TEAM_PULSE_LOCAL_JWT_SECRET='replace-with-at-least-32-random-local-bytes'
docker compose up -d
mvn spring-boot:run
```

PostgreSQL listens on `127.0.0.1:5434`, database `teampulse_event_tracking`. The local application port is `8084` in the repository start script. Generate a local token with the Habit Service utility.

## APIs

Bearer authentication is required except health/OPTIONS. Only `EMPLOYEE` or `MANAGER` may call self endpoints; `ADMIN` is denied. Employee identity comes only from `employee_id`.

- `POST /v1/activity-completions` — create a completion; requires `Idempotency-Key`.
- `GET /v1/me/activity-completions?limit=50&offset=0` — caller's paginated completions.
- `GET /v1/me/streaks` — caller's current/best streak projection.

The POST body supports `activityType`, `completionTime`, `timeZone`, and optional `habitId`, `challengeId`, `teamId`, and `sharingScope`. Allowed activity types are `WALKING`, `RUNNING`, `CYCLING`, `SWIMMING`, `YOGA`, `MEDITATION`, `WORKOUT`, and `OTHER`. An optional habit reference must match a trusted local active owner projection; no live Habit database or event ingress is required by the HTTP API, and missing/deleted references fail safely.

Responses use `Cache-Control: private, no-store` and problem-detail errors.

## Idempotency and streaks

A completion write and outbox rows use one transaction. Identical employee/idempotency-key payload retries return the original completion; changed payloads return `409`. Idempotency records do not have an implemented expiry.

Each distinct local calendar day counts once. Streak reads/writes derive current/best runs and account for the latest completion's IANA zone. Time-only changes can alter `currentCount` without emitting an event.

## Events and integrations

Flyway migrations `V1`–`V2` own completions, streak projections, and outbox delivery state. Committed completions create `ActivityCompleted.v1`; streak changes create `StreakUpdated.v1`. EventBridge publishing is optional and disabled by default.

Habit-linked references use an internal projector interface; this repository has no authenticated HTTP ingress, EventBridge rule, Lambda adapter, replay endpoint, or DLQ. Challenge/team references are not authenticated or verified by this service.

## JWT and configuration

Local HS256 validation requires `TEAM_PULSE_LOCAL_JWT_SECRET` (at least 32 bytes), issuer `http://teampulse.local/issuer`, and audience `teampulse-api` unless explicitly overridden consistently. Deployed profiles require `TEAM_PULSE_JWT_ISSUER`, `TEAM_PULSE_API_AUDIENCE`, and `TEAM_PULSE_JWT_SECRET`.

Event delivery variables include `TEAMPULSE_EVENTBRIDGE_ENABLED`, `EVENTBRIDGE_BUS_NAME`, and `AWS_REGION`. AWS delivery is disabled unless explicitly enabled.

## OpenAPI / Swagger

With the local service running on port `8084`:

- Swagger UI: `http://localhost:8084/swagger-ui/index.html`
- OpenAPI JSON: `http://localhost:8084/v3/api-docs`
- OpenAPI YAML: `http://localhost:8084/v3/api-docs.yaml`

The UI describes Bearer JWT authentication. Only the documentation resources are public; activity and streak endpoints retain their existing authorization rules.

## Tests

```sh
mvn test
```

Unit and MVC tests run without PostgreSQL. PostgreSQL 16 Testcontainers integration tests skip if Docker is unavailable.

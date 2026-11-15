# TeamPulse Notification Service

The Notification Service owns notification preferences, event processing state, and notification history in PostgreSQL. It does not publish events or implement a production notification provider.

## Critical status

Production notification delivery is not approved or implemented. The catalog's channel, consent, quiet-hours, team resolution, template, privacy, retention, and provider behavior remain unresolved. Default delivery is disabled. Local delivery is only an opt-in in-memory simulation and sends no external message.

## Local run

```sh
export SPRING_PROFILES_ACTIVE=local
export NOTIFICATION_DB_URL=jdbc:postgresql://localhost:5436/notification
export NOTIFICATION_DB_USER=notification
export NOTIFICATION_DB_PASSWORD='local-only-change-me'
export TEAM_PULSE_LOCAL_JWT_SECRET='replace-with-at-least-32-random-local-bytes'
docker compose up -d
mvn spring-boot:run
```

PostgreSQL is exposed at `127.0.0.1:5436`; local application port is `8086`. Set `NOTIFICATION_LOCAL_DELIVERY=true` only to enable the local in-memory simulator.

## APIs

All endpoints require `EMPLOYEE` or `MANAGER`; `ADMIN` alone is denied. Employee identity comes only from `employee_id`. Responses use private/no-store cache policy and problem-detail errors.

- `GET /v1/me/notification-preferences` — return the caller's local opt-in and quiet-hours state.
- `PATCH /v1/me/notification-preferences` — update `localOptIn` and/or the complete quiet-hours triple.
- `GET /v1/me/notifications?limit=50&offset=0` — caller's notification history metadata.
- `PATCH /v1/me/notifications/{notificationId}/read` — idempotently mark an owned notification read.

Unknown fields and partial/invalid quiet-hours updates are rejected. If quiet hours are configured, they conservatively block all local simulated delivery. Opt-out cancels pending and leased work.

## Event ingestion

There is no public HTTP event-ingress endpoint. `EventBridgeIngestionAdapter.handle(JsonNode)` accepts a trusted native envelope and calls the transactional `EventProcessor`. Transport source authorization must be enforced by the invoking runtime.

Only native v1 `NotificationRequested.v1` from `com.teampulse.challenge` or `com.teampulse.eventtracking` is accepted. Challenge, Event Tracking, Habit, and Identity outboxes currently emit their domain events, not `NotificationRequested.v1`; no deployed producer/integration exists.

Processing validates the envelope/detail, event IDs, versions, aggregate IDs, and canonical correlation data. Raw payload fields are not persisted, and unknown fields are excluded from request identity but remain in canonical event conflict identity.

## Local delivery worker

The worker claims leased rows with PostgreSQL row locks and calls an in-memory provider only. It stores no external message. A crash after provider acceptance and before status persistence can duplicate at-least-once delivery. Opt-out or preference changes can race an already-started call.

Notification state includes pending, sent, read, lease, retry, and preference/suppression records. Provider exceptions do not leak payloads and return work to pending after a retry delay.

## JWT and database

Flyway migration `V1` owns notification tables. JPA is configured to validate rather than create the schema.

Local JWT validation requires `TEAM_PULSE_LOCAL_JWT_SECRET`. Deployed profiles require the approved issuer/audience/shared secret and secure database credentials. Deployed profiles cannot enable `NOTIFICATION_LOCAL_DELIVERY`.

Database variables are `NOTIFICATION_DB_URL`, `NOTIFICATION_DB_USER`, and `NOTIFICATION_DB_PASSWORD`.

## OpenAPI / Swagger

With the local service running on port `8086`:

- Swagger UI: `http://localhost:8086/swagger-ui/index.html`
- OpenAPI JSON: `http://localhost:8086/v3/api-docs`
- OpenAPI YAML: `http://localhost:8086/v3/api-docs.yaml`

The UI describes Bearer JWT authentication. Only the documentation resources are public; notification preferences and history retain their existing authorization rules.

## Tests

```sh
mvn clean verify
```

Tests cover signed JWT validation, event identity, duplicate/stale/conflicting replay, authorization, preferences, quiet-hours deferral, opt-out, and retry/lease recovery. PostgreSQL 16 Testcontainers suites skip when Docker is unavailable.

Production provider, consent, channel/address resolution, team targets, retention, EventBridge routing, retry/DLQ, alerts, and deployed security controls remain unimplemented.

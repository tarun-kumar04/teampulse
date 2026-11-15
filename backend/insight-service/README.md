# TeamPulse Insight Service

The Insight Service owns a DynamoDB projection for personal and team challenges/activities. Java 21/Spring Boot 3.5 code reads only its projection store and never another service's database.

## Local run

```sh
docker compose up -d dynamodb-local
export DYNAMODB_ENDPOINT=http://localhost:8000
export SPRING_PROFILES_ACTIVE=local
export TEAM_PULSE_LOCAL_JWT_SECRET='replace-with-at-least-32-random-local-bytes'
mvn spring-boot:run
```

Create a DynamoDB table before starting the application in local development. It uses partition key `PK` and sort key `SK`, both String. The application and repository scripts do not create production tables automatically. The start script initializes the local table with AWS CLI.

Local application port: `8085`.

## APIs

- `GET /v1/me/insights` — the caller's own trends, paginated activities, latest streak, challenge progress, and badges.
- `GET /v1/teams/{teamId}/insights?period=CURRENT_MONTH|PREVIOUS_MONTH` — Manager-only cohort aggregate for a team in the validated JWT `team_ids` claim.

Personal insight query parameters include UTC `from`, UTC `to`, `activityType`, `limit`, and `offset`. Windows are end-exclusive and limited to 365 days. Employee identity comes only from `employee_id`.

The team endpoint has fixed UTC calendar-month windows. Fewer than five distinct contributing employees returns `suppressed=true` with no metrics or count. Five or more returns aggregate metrics and cohort count. The `k >= 5` threshold is a project assumption, not an approved external policy.

Admin-only tokens cannot read wellness insights. Team responses do not contain member IDs or individual scores/streaks.

## DynamoDB model

The service-owned table uses `PK`/`SK`, payload JSON, event/aggregate versions, and tombstones. Event markers and projection writes use `TransactWriteItems` with duplicate and stale-version guards. The application never creates production tables or exposes event-ingress HTTP endpoints.

Supported projected event types:

- Event Tracking: `ActivityCompleted.v1`, `StreakUpdated.v1`
- Challenge: `ChallengeJoined.v1`, `ChallengeProgressUpdated.v1`, `BadgeAwarded.v1`
- Habit: `HabitCreated.v1`, `HabitSharingChanged.v1`, `HabitDeleted.v1`

Team challenge progress is projected by team and employee only for aggregate calculation. Streaks and activity facts remain employee-private and are never included in manager team aggregates.

## JWT and configuration

Local validation uses the local issuer `http://teampulse.local/issuer`, audience `teampulse-api`, and `TEAM_PULSE_LOCAL_JWT_SECRET`. Deployed profiles require `TEAM_PULSE_JWT_ISSUER`, `TEAM_PULSE_API_AUDIENCE`, and `TEAM_PULSE_JWT_SECRET`.

Set `DYNAMODB_ENDPOINT` for DynamoDB Local or the service's AWS endpoint configuration. AWS credentials and resources are deployment concerns; no production infrastructure is provisioned by this repository.

## OpenAPI / Swagger

With the local service running on port `8085`:

- Swagger UI: `http://localhost:8085/swagger-ui/index.html`
- OpenAPI JSON: `http://localhost:8085/v3/api-docs`
- OpenAPI YAML: `http://localhost:8085/v3/api-docs.yaml`

The UI describes Bearer JWT authentication. Only the documentation resources are public; individual and team insight endpoints retain their existing authorization rules.

## Tests

```sh
mvn clean verify
```

Unit tests cover event validation, duplicate and stale events, and projections. MVC tests cover authorization, filters/pagination, aggregate calculation, and four-versus-five suppression.

The default MVC test profile uses an isolated in-memory store. DynamoDB integration against a real local table remains deployment/integration validation.

## Integration gaps

Team authorization currently trusts validated `team_ids` JWT claims; it does not call Identity live. EventBridge rules, source mappings, Lambda, IAM, table provisioning, publishing `TeamInsightUpdated.v1`, retention, replay/DLQ, and AWS deployment are not implemented.

# TeamPulse Challenge Service

The Challenge Service owns team challenge definitions, participation consent, scoring, badges, and privacy-limited team progress. It uses Java 21, Spring Boot 3.5, PostgreSQL, JPA, Flyway, and Spring Security JWT validation.

## Local run

```sh
cp .env.example .env
set -a
source .env
set +a
docker compose up -d postgres
SPRING_PROFILES_ACTIVE=local mvn spring-boot:run
```

PostgreSQL is local at `127.0.0.1:5433`, database `teampulse_challenge`. The application local port is `8083` in the repository start script.

Use the profile-gated local token helper with the same local secret and issuer/audience:

```sh
SPRING_PROFILES_ACTIVE=local python3 ../habit-service/scripts/generate-local-token.py <employee-uuid> --team-id <team-uuid> --role EMPLOYEE
```

No HTTP token-minting endpoint exists.

## APIs

All endpoints require a Bearer JWT and use private/no-store responses and problem-detail errors.

- `GET /v1/challenges` — challenges for teams in the validated `team_ids` claim.
- `GET /v1/challenges/{challengeId}` — one team-scoped challenge.
- `POST /v1/challenges` — Manager for the target team or Admin creates a challenge; requires `Idempotency-Key`.
- `PATCH /v1/challenges/{challengeId}` — update an allowed lifecycle or challenge field.
- `POST /v1/challenges/{challengeId}/archive` or its implemented review/archive route — lifecycle administration for an authorized Manager/Admin.
- `POST /v1/challenges/{challengeId}/participations` — Employee joins with an optional leaderboard opt-in; requires `Idempotency-Key`.
- `DELETE /v1/challenges/{challengeId}/participations/me` — Employee leaves; requires `Idempotency-Key`.
- `GET /v1/me/challenges` — caller participation and progress.
- `GET /v1/me/badges` — caller awards.
- `GET /v1/challenges/{challengeId}/leaderboard` — opted-in active participants only; caller must be an Employee participant, not Manager/Admin.
- `GET /v1/challenges/{challengeId}/team-progress` — Manager for the challenge team only.

No endpoint accepts a caller-specified participant or owner employee ID.

Create/join/leave idempotency is scoped to employee and operation and retained for 24 hours. A reused key with changed request data returns `409`.

## Scoring and privacy

Challenge scoring is event-fed: the service applies stored `pointsPerActivity` rules to validated `ActivityCompleted.v1` details. It never records activity completions itself. A completion is eligible only for an active participation, allowed activity type, team reference when supplied, and completion time inside the challenge interval.

Leaderboard entries include only active consenting participants and are capped at 100. Manager team progress is a rounded average and is suppressed below five distinct active participants. The `k >= 5` threshold is project policy and must receive external privacy approval before use as a production guarantee.

## Database and events

Flyway migrations `V1`–`V3` own challenge definitions, participation, progress, badges, lifecycle status, idempotency, and outbox state. The outbox emits `ChallengeJoined.v1`, `ChallengeProgressUpdated.v1`, and `BadgeAwarded.v1` when a deployed publisher handles it.

EventBridge publishing/Lambda rules/targets, replay/DLQ infrastructure, Notifications, and AWS deployment are not configured in this repository. The Challenge service makes no live Habit, Identity, or Event Tracking database calls.

## JWT and configuration

Local validation uses `TEAM_PULSE_LOCAL_JWT_SECRET`; deployed profiles require `TEAM_PULSE_JWT_ISSUER`, `TEAM_PULSE_API_AUDIENCE`, and `TEAM_PULSE_JWT_SECRET`, each at least 32 bytes. Team scope comes from signed `team_ids`; team-claim freshness/revocation remains a deployment policy.

EventBridge variables are conditional and delivery is disabled by default.

## OpenAPI / Swagger

With the local service running on port `8083`:

- Swagger UI: `http://localhost:8083/swagger-ui/index.html`
- OpenAPI JSON: `http://localhost:8083/v3/api-docs`
- OpenAPI YAML: `http://localhost:8083/v3/api-docs.yaml`

The UI describes Bearer JWT authentication. Only the documentation resources are public; challenge and participation endpoints retain their existing authorization rules.

## Tests

```sh
mvn clean verify
```

The suite covers eligibility, deduplication, scoring, badge awards, outbox writes, idempotency, JWT behavior, and privacy suppression. PostgreSQL Testcontainers tests skip if Docker is unavailable.

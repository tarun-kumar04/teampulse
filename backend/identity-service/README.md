# TeamPulse Identity Service

Identity owns employee records, credential hashes, roles, teams, memberships, login, JWT issuance, and identity lifecycle events. It does not own wellness records or write another service's database.

## Technology and data

- Java 21, Spring Boot 3.5, Spring Security
- PostgreSQL 16 database `teampulse_identity`, local host port `5435`
- JPA with `ddl-auto: validate`
- Flyway migrations `V1` through `V3`
- BCrypt password hashes
- HS256 JWT issuance and a transactional event outbox

The local profile uses PostgreSQL and synthetic demo identities. The deployed profile requires approved issuer/audience/signing configuration and HTTPS workload authorization.

## Run locally

Install JDK 21 and Maven 3.9+. From the repository root:

```sh
cp .env.example .env
# Set the local database and JWT values.
docker compose up -d identity-postgres
cd backend/identity-service
SPRING_PROFILES_ACTIVE=local mvn spring-boot:run
```

The service runs on port `8081`. `POST /v1/auth/login` verifies a local Identity credential and issues the signed access JWT; there is no separate token-minting utility endpoint or OAuth2/OIDC provider integration.

## Authentication and authorization

`POST /v1/auth/login` accepts a username and password and verifies an enabled employee credential. It returns an HS256 access token with a default lifetime of `900` seconds. Required claims include `sub`, `employee_id`, `roles`, `team_ids`, issuer, audience, `iat`, `nbf`, and `exp`.

Supported roles are:

- `EMPLOYEE`: personal and owned record access.
- `MANAGER`: personal access plus approved team operations/aggregates.
- `ADMIN`: Identity and challenge administration; not granted wellness insight access.

`/v1/admin/**` requires `ADMIN`. `/v1/me/**` derives employee identity from the JWT. `/internal/v1/team-membership/authorize` requires the configured Identity workload token.

Local-only values are named `TEAM_PULSE_LOCAL_JWT_SECRET` and `TEAM_PULSE_LOCAL_JWT_ISSUER`. Deployed profiles require `TEAM_PULSE_JWT_ISSUER`, `TEAM_PULSE_API_AUDIENCE`, `TEAM_PULSE_JWT_SECRET`, and `TEAM_PULSE_IDENTITY_WORKLOAD_TOKEN`. Secrets must come from the deployment secret manager and are not committed.

## APIs

- `POST /v1/auth/login` — username/password login; returns a short-lived Bearer token.
- `GET /v1/me` — current employee identity and active status.
- `GET /v1/me/teams` — teams for the current employee.
- `POST /v1/admin/employees` — provision an employee subject.
- `PATCH /v1/admin/employees/{employeeId}` — update roles or active status.
- `POST /v1/admin/teams` — create a team.
- `PUT /v1/admin/teams/{teamId}/members/{employeeId}` — add membership.
- `DELETE /v1/admin/teams/{teamId}/members/{employeeId}` — remove membership.
- `POST /internal/v1/team-membership/authorize` — workload-authenticated membership/lifecycle check for other services.

Unknown or inactive employee/team identities are not disclosed through cross-service authorization. Membership changes advance a membership version; deactivation/reactivation advances a lifecycle generation.

## Demo identity bootstrap

Flyway `V3` creates deterministic synthetic employee and team records in local Identity databases. It does not create passwords. Credentials are provisioned separately through the explicit opt-in bootstrap application:

```sh
SPRING_PROFILES_ACTIVE=local mvn \
  -Dspring-boot.run.main-class=com.teampulse.identity.bootstrap.IdentityCredentialBootstrapApplication \
  -Dspring-boot.run.arguments=--teampulse.identity.credentials-bootstrap.enabled=true \
  spring-boot:run
```

This command runs without an HTTP server and writes generated demo credentials to `secure-output/teampulse-demo-credentials.txt` with restricted ownership/mode. That directory is Git-ignored. Never copy credentials into documentation, logs, source, or chat. The bootstrap refuses insecure filesystem state and does not overwrite an existing final credential file.

## Event delivery

The Identity outbox atomically persists `TeamMembershipChanged.v1` and `EmployeeDeactivated.v1` records. Delivery is disabled unless `TEAM_PULSE_EVENTBRIDGE_ENABLED=true`. Delivery configuration uses `AWS_REGION`, `TEAM_PULSE_EVENTBRIDGE_BUS_NAME`, and `TEAM_PULSE_EVENTBRIDGE_POLL_INTERVAL_MS`. EventBridge rules, targets, DLQs, IAM, and AWS resources are deployment work.

The publisher uses bounded retries and PostgreSQL `SKIP LOCKED`; crash/duplicate replay requires stable event IDs and consumer deduplication.

## OpenAPI / Swagger

With the local service running on port `8081`:

- Swagger UI: `http://localhost:8081/swagger-ui/index.html`
- OpenAPI JSON: `http://localhost:8081/v3/api-docs`
- OpenAPI YAML: `http://localhost:8081/v3/api-docs.yaml`

The login operation is documented without JWT authentication; employee APIs use Bearer JWT, while the internal membership authorization API is documented with its separate workload Bearer credential. Documentation endpoints are public, but business APIs retain their existing authorization rules.

## Tests

```sh
mvn clean verify
```

Unit/MVC tests verify credential, JWT, authorization, and administration behavior. PostgreSQL integration tests use Testcontainers and skip if Docker is unavailable.

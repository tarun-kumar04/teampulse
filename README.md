# TeamPulse

TeamPulse is a monorepo for a corporate wellness and team-engagement platform. It addresses the difficulty of supporting healthy employee routines and team participation without making individual wellness records visible to managers by default. The project provides private habits and activity history, explicit team sharing, team challenges, personal and privacy-suppressed insights, and notification preferences.

## Goals and features

- Give employees an authenticated place to manage personal wellness habits and activity completions.
- Enable optional, field-limited habit sharing and team challenges without bypassing service authorization.
- Provide employee-private insights and team-level aggregates with small-cohort suppression.
- Keep notification preferences employee-controlled; external notification delivery is not implemented.

## Project status

- The Identity, Habit, Challenge, Event Tracking, Insight, and Notification services are implemented as independent Spring Boot applications.
- Personal wellness data is private by default. Manager access is limited to explicitly authorized team aggregates and never exposes individual wellness records.
- PostgreSQL is used by the PostgreSQL-backed services. Insight uses DynamoDB Local/ DynamoDB.
- Event publishers, local SQS workers, LocalStack routing, and projectors exist in parts of the codebase. The repository does not contain a deployed AWS inventory; production EventBridge routes/consumers and Lambda deployments are not established by source code alone.
- Recommendation Microservice is not present and remains a pending component; no endpoint or datastore is claimed for it.
- `teampulse-web` is the static SvelteKit application. `teampulse-stencil-ui` is a reusable Stencil Web Component library.

## Architecture

| Module                           | Responsibility                                                                                        |            Port |
| -------------------------------- | ----------------------------------------------------------------------------------------------------- | --------------: |
| `backend/identity-service`       | Employees, credentials, roles, teams, memberships, login, JWT issuance, and Identity lifecycle events |            8081 |
| `backend/habit-service`          | Owner-private habits and explicit team field sharing                                                  |            8082 |
| `backend/challenge-service`      | Challenge definitions, participation, scoring, badges, and privacy-limited progress                   |            8083 |
| `backend/event-tracking-service` | Employee-private activity completions and streak projections                                          |            8084 |
| `backend/insight-service`        | Personal and team-level projections in DynamoDB                                                       |            8085 |
| `backend/notification-service`   | Private notification preferences/history and an opt-in local simulator                                |            8086 |
| `frontend/teampulse-web`         | Static employee, Manager, and Admin UI                                                                | Vite dev server |
| `frontend/teampulse-stencil-ui`  | Framework-independent Web Components ([npm: `teampulse-ui`](https://www.npmjs.com/package/teampulse-ui)) | library |

Each service owns its data and exposes its own API. Services do not write another service's database.

```mermaid
flowchart LR
   Browser[Employee / Manager browser running SvelteKit client] -->|HTTPS in deployment; local HTTP| Web[SvelteKit web app on Amplify in the stated deployment]
   Browser -->|Per-service REST calls with Bearer JWT| Gateway[API Gateway; public route mappings unverified]
   Gateway -->|HTTP :80| ALB[Application Load Balancer]
   ALB --> Identity[Identity Service]
   ALB --> Habit[Habit Service]
   ALB --> Challenge[Challenge Service]
   ALB --> Events[Event Tracking Service]
   ALB --> Insight[Insight Service]
   ALB --> Notify[Notification Service]
   Identity -->|Issues JWT / membership authorization REST| Habit
   Habit -->|Transactional outbox events| Bus[EventBridge; deployed routing unverified]
   Events -->|Transactional outbox events| Bus
   Challenge -->|Transactional outbox events| Bus
   Identity -->|Transactional outbox events| Bus
   Bus -.->|LocalStack queues/projectors only; AWS consumer routes not verified| Projections[Service-owned projectors]
   Identity --> IdDB[(Identity PostgreSQL)]
   Habit --> HabitDB[(Habit PostgreSQL)]
   Challenge --> ChallengeDB[(Challenge PostgreSQL)]
   Events --> EventDB[(Event Tracking PostgreSQL)]
   Notify --> NotifyDB[(Notification PostgreSQL)]
   Insight --> InsightDB[(Insight DynamoDB table)]
```

The diagram distinguishes implemented service/API and outbox code from unverified AWS event routing. See the [architecture overview](docs/architecture.md) and [network architecture notes](docs/network-architecture.md) for deployment status and limitations.

## Published Github code
https://github.com/tarun-kumar04/teampulse

## Published npm UI component library

The reusable Stencil-based Web Component library is also published on npm as [`teampulse-ui`](https://www.npmjs.com/package/teampulse-ui).

Install it in a project with:

```sh
npm install teampulse-ui
```

Package page: <https://www.npmjs.com/package/teampulse-ui>

The package is maintained in this repository under `frontend/teampulse-stencil-ui`.

## Technology stack

- Java 21 and Spring Boot 3.x
- Spring Security and HS256 JWT validation
- PostgreSQL 16, JPA, and Flyway
- DynamoDB Local and AWS DynamoDB
- DynamoDB Local and LocalStack for local AWS emulation
- SvelteKit, Svelte 5 runes, TypeScript, Vite, and Vitest
- Stencil and TypeScript Web Components
- Maven and npm

## Repository structure

```text
backend/                 Independently owned Spring Boot services
frontend/teampulse-web/  Static SvelteKit application
frontend/teampulse-stencil-ui/ Reusable Stencil components
scripts/local/           Infrastructure, build, start, health-check, and utility scripts
docs/architecture/       Architecture and integration specifications
docs/decisions/          Architecture decision records
```

## Prerequisites

- JDK 21
- Maven 3.9+
- Docker or Podman with Compose support
- Node.js with npm
- Python 3 for local scripts
- AWS CLI v2 for initializing DynamoDB Local
- `lsof` and `curl` for the provided start/health scripts on macOS/Linux

## Local quick start

1. Copy the safe example environment file:

   ```sh
   cp .env.example .env
   # Replace placeholder passwords/secrets locally; never commit .env.
   ```

2. Start infrastructure only:

   ```sh
   docker compose up -d
   ```

   Podman users may use the equivalent `podman compose up -d` command.

3. Build all service JARs:

   ```sh
   scripts/local/build-services.sh
   ```

4. Start the six Spring Boot applications:

   ```sh
   scripts/local/start-services.sh
   ```

   The services run as local JVM processes; the application services are not containerized by the root Compose file.

5. Check service health:

   ```sh
   scripts/local/health-check.sh
   ```

Stop JVM processes and infrastructure with:

```sh
scripts/local/stop-services.sh
docker compose down
```

To run the frontend:

```sh
cd frontend/teampulse-web
cp .env.example .env
npm install
npm run dev
```

## Local ports and data stores

| Resource                  | Host port |
| ------------------------- | --------: |
| Identity PostgreSQL       |      5435 |
| Habit PostgreSQL          |      5432 |
| Challenge PostgreSQL      |      5433 |
| Event Tracking PostgreSQL |      5434 |
| Notification PostgreSQL   |      5436 |
| DynamoDB Local            |      8000 |
| LocalStack                |      4566 |

Identity, Habit, Challenge, Event Tracking, and Notification use service-owned PostgreSQL databases. Insight uses a service-owned DynamoDB table with `PK` and `SK` keys. Flyway creates and validates PostgreSQL schemas; JPA uses `ddl-auto: validate`.

## API documentation

Each local Spring Boot service serves Swagger UI while it is running:

| Service        | Local Swagger UI                              |
| -------------- | --------------------------------------------- |
| Identity       | `http://localhost:8081/swagger-ui/index.html` |
| Habit          | `http://localhost:8082/swagger-ui/index.html` |
| Challenge      | `http://localhost:8083/swagger-ui/index.html` |
| Event Tracking | `http://localhost:8084/swagger-ui/index.html` |
| Insight        | `http://localhost:8085/swagger-ui/index.html` |
| Notification   | `http://localhost:8086/swagger-ui/index.html` |

Each service also serves `/v3/api-docs` and `/v3/api-docs.yaml`. Public Gateway Swagger URLs are intentionally omitted until deployed API Gateway routes are confirmed. See [central API documentation](docs/api-documentation.md) for all URLs, authentication notes, and implemented API paths. Recommendation Microservice is absent; no API documentation is claimed for it.

## Authentication summary

The Identity Service exposes username/password login at `POST /v1/auth/login`. It issues short-lived HS256 JWTs containing `employee_id`, `roles`, and `team_ids`, subject, issuer, audience, and timestamps. The current web client keeps the token in memory and mirrors it to browser `sessionStorage` for reload restoration, then clears it on logout or `401`; this differs from the memory-only frontend proposal in ADR 0004 and remains a security-review item.

Use EMPLOYEE for personal records and participation, MANAGER for personal access plus approved team administration/aggregates, and ADMIN for Identity and challenge administration. Admin is not granted wellness insight access.

## Validation

```sh
# Backend modules
for module in identity habit challenge event-tracking insight notification; do
  mvn -f "backend/${module}-service/pom.xml" clean verify
done

# SvelteKit frontend
cd frontend/teampulse-web
npm test
npm run check
npm run build

# Stencil library
cd ../teampulse-stencil-ui
npm test
npm run build
npm pack --dry-run
```

Testcontainers suites skip when a Docker-compatible daemon is unavailable. Do not interpret a skipped integration test as a passing database integration.

## Documentation

- [TeamPulse Web README](frontend/teampulse-web/README.md)
- [Stencil UI README](frontend/teampulse-stencil-ui/README.md)
- [Identity Service README](backend/identity-service/README.md)
- [Habit Service README](backend/habit-service/README.md)
- [Challenge Service README](backend/challenge-service/README.md)
- [Event Tracking Service README](backend/event-tracking-service/README.md)
- [Insight Service README](backend/insight-service/README.md)
- [Notification Service README](backend/notification-service/README.md)

Architecture references:

- [Architecture overview](docs/architecture.md)
- [API documentation and local Swagger URLs](docs/api-documentation.md)
- [Network architecture diagram and deployment evidence](docs/network-architecture.md)
- [Detailed local setup guide](docs/local-setup.md)
- [Initial architecture](docs/architecture/initial-architecture.md)
- [Service boundaries and data](docs/architecture/service-boundaries-and-data.md)
- [Security and privacy](docs/architecture/security-and-privacy.md)
- [Event catalog](docs/architecture/event-catalog.md)
- [Manual AWS deployment plan](docs/architecture/aws-manual-deployment.md)

The AWS deployment document is a plan, not evidence of deployed resources.

# TeamPulse Local Setup Guide

This guide uses the repository's hybrid workflow: Docker Compose runs local infrastructure, while the six Spring Boot applications run as local Java processes. It does not start application containers and does not change the Compose configuration.

## 1. Prerequisites

- Git.
- JDK 21 and Maven 3.9+.
- Docker Engine/Desktop with Compose v2, or a Podman installation with a compatible `podman compose` provider.
- Node.js with npm for the SvelteKit frontend (the repository does not pin a Node.js major version).
- Python 3, AWS CLI v2, `curl`, and `lsof` for the supplied helper scripts.

Verify the Java runtime used by Maven with `java -version` and `mvn -version`. The start script requires Java 21 and can locate Homebrew OpenJDK 21 on macOS.

## 2. Clone and configure

From the desired parent directory:

```sh
git clone <repository-url> teampulse
cd teampulse
cp .env.example .env
```

The root `.env.example` contains local-only placeholders for Compose and the local profile. Before starting, replace the database passwords with unique local-only values and set `TEAM_PULSE_LOCAL_JWT_SECRET` to a random value of at least 32 bytes. Generate a candidate locally with `openssl rand -base64 48`, then place it in `.env`; do not paste it into source, logs, documentation, or chat. Do not configure production JWT secrets for local work. Keep `.env` untracked.

The main variables are:

| Variable group                                                                                                                                                                       | Purpose                                                                                                                        |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------ |
| `IDENTITY_DB_*`, `HABIT_DB_*`, `CHALLENGE_DB_*`, `EVENT_TRACKING_DB_*`, `NOTIFICATION_DB_*`                                                                                          | Local database usernames/passwords and host ports for service-owned PostgreSQL instances.                                      |
| `*_HTTP_PORT`                                                                                                                                                                        | Local application ports; defaults are 8081–8086.                                                                               |
| `TEAM_PULSE_LOCAL_JWT_SECRET`, `TEAM_PULSE_LOCAL_JWT_ISSUER`, `TEAM_PULSE_API_AUDIENCE`                                                                                              | Local token signature and trust settings. Use a matching issuer/audience/secret for token generation and validation.           |
| `TEAM_PULSE_LOCAL_MEMBERSHIPS`                                                                                                                                                       | Synthetic membership fixture used by local profiles; not an organization directory.                                            |
| `TEAM_PULSE_IDENTITY_BASE_URL`, `TEAM_PULSE_IDENTITY_WORKLOAD_TOKEN`                                                                                                                 | Local Identity address/token used by Habit's local authorization integration.                                                  |
| `DYNAMODB_LOCAL_HOST_PORT`, `DYNAMODB_ENDPOINT`, `INSIGHT_DYNAMODB_TABLE`                                                                                                            | Insight's DynamoDB Local endpoint, host port, and local table name.                                                            |
| `LOCALSTACK_HOST_PORT`, `AWS_DEFAULT_REGION`, `TEAM_PULSE_LOCAL_AWS_REGION`                                                                                                          | LocalStack EventBridge/SQS endpoint port and local-only region. Compose sets test credentials inside LocalStack.               |
| `TEAM_PULSE_LOCAL_EVENTBRIDGE_ENDPOINT`                                                                                                                                              | Optional local EventBridge override; defaults to `http://localhost:4566`.                                                      |
| `TEAM_PULSE_LOCAL_SQS_ENABLED`, `TEAM_PULSE_LOCAL_SQS_ENDPOINT`, `TEAM_PULSE_LOCAL_SQS_QUEUE_URL`, `TEAM_PULSE_LOCAL_SQS_POLL_INTERVAL_MS`, `TEAM_PULSE_LOCAL_SQS_WAIT_TIME_SECONDS` | Enable/point local queue pollers and tune polling/wait duration. Queue URLs default to service-specific LocalStack queues.     |
| `TEAM_PULSE_LOCAL_AWS_ACCESS_KEY_ID`, `TEAM_PULSE_LOCAL_AWS_SECRET_ACCESS_KEY`                                                                                                       | Dummy local credentials used only to call LocalStack; defaults are `test`. They are not AWS account credentials.               |
| `TEAMPULSE_EVENTBRIDGE_ENABLED`                                                                                                                                                      | Local EventBridge publishing toggle in Habit, Challenge, and Event Tracking profiles.                                          |
| `TEAM_PULSE_EVENTBRIDGE_ENABLED`                                                                                                                                                     | Identity Service's equivalent local publishing toggle (note the different spelling used by its configuration).                 |
| `NOTIFICATION_LOCAL_DELIVERY`                                                                                                                                                        | Opt-in switch for the local in-memory notification simulator; default is disabled and it sends no external message.            |
| `TEAM_PULSE_JWT_SECRET`                                                                                                                                                              | Deployed-profile signing/validation key only; it is not needed for local-profile runs. Never put a production value in `.env`. |

Root Compose interpolates the explicit service-scoped `*_DB_*` values and emulator host ports; it does not use a shared database credential. The `.env.example` also contains a generic `POSTGRES_PASSWORD` placeholder for legacy/module-specific workflows; it is not consumed by the root Compose file. Values in the example file are never suitable for AWS.

## 3. Start infrastructure only

From the repository root, Compose starts five PostgreSQL containers, DynamoDB Local, and LocalStack with EventBridge/SQS. It does not start Spring Boot services.

```sh
docker compose up -d
docker compose ps
```

For Podman, use `podman compose up -d` and `podman compose ps` if the installed Compose provider supports the file. The PostgreSQL ports bind to loopback:

| Container                 | Database                          | Local host port |
| ------------------------- | --------------------------------- | --------------: |
| Identity PostgreSQL       | `teampulse_identity`              |            5435 |
| Habit PostgreSQL          | `teampulse_habit`                 |            5432 |
| Challenge PostgreSQL      | `teampulse_challenge`             |            5433 |
| Event Tracking PostgreSQL | `teampulse_event_tracking`        |            5434 |
| Notification PostgreSQL   | `notification`                    |            5436 |
| DynamoDB Local            | Insight table `teampulse-insight` |            8000 |
| LocalStack (Events, SQS)  | Local event bus/queues            |            4566 |

Named volumes retain database/table data across ordinary `docker compose down` and restart. The LocalStack ready hook configures local rules and SQS queues; this is a development simulator, not a production AWS deployment.

## 4. Database and local event initialization

PostgreSQL services run Flyway migrations automatically when each Spring Boot service starts. JPA is configured to validate the migrated schema; do not create or alter schemas manually for normal startup.

DynamoDB Local does not auto-create the Insight table when launching an individual service. From the repository root, initialize the local table with the supplied AWS CLI helper:

```sh
scripts/local/init-dynamodb.sh
```

The all-service start script runs this initialization itself after checking DynamoDB Local. LocalStack routing is initialized by `scripts/localstack/10-configure-event-routing.sh` when the LocalStack container becomes ready. Local routes use EventBridge and SQS queues/DLQs where configured; they do not prove that AWS Lambda or production EventBridge routing is deployed.

## 5. Build and start backend services

### Recommended: build and launch all six local JVM services

Keep infrastructure running, ensure `.env` is configured, then run:

```sh
scripts/local/build-services.sh
scripts/local/start-services.sh
```

The build script packages six JARs and skips tests. The start script loads root `.env`, sets Spring profile `local`, checks ports/JARs and DynamoDB, initializes the Insight table, and starts each JAR as a local JVM process. Logs and PID files are written under `/tmp/teampulse-logs` and `/tmp/teampulse-pids`.

| Service        | Local HTTP port | Health URL                              |
| -------------- | --------------: | --------------------------------------- |
| Identity       |            8081 | `http://localhost:8081/actuator/health` |
| Habit          |            8082 | `http://localhost:8082/actuator/health` |
| Challenge      |            8083 | `http://localhost:8083/actuator/health` |
| Event Tracking |            8084 | `http://localhost:8084/actuator/health` |
| Insight        |            8085 | `http://localhost:8085/actuator/health` |
| Notification   |            8086 | `http://localhost:8086/actuator/health` |

Check all six with `scripts/local/health-check.sh`. A healthy service returns HTTP 200 and `{"status":"UP"}` from the health endpoint.

### Run one service from Maven

After Compose dependencies are up, from the repository root load local environment values into your shell, then start only the required module. For example:

```sh
set -a
source .env
set +a
cd backend/habit-service
SPRING_PROFILES_ACTIVE=local mvn spring-boot:run
```

Use the matching directory for `identity-service`, `habit-service`, `challenge-service`, `event-tracking-service`, `insight-service`, or `notification-service`. The other services' local database variables are harmless in the process environment; only the selected app uses its configuration. If running Insight alone, run `scripts/local/init-dynamodb.sh` from the repository root first. Local Habit sharing uses the configured synthetic local membership mapping; deployed-profile Identity authorization is not emulated as a live cloud service.

## 6. Frontend

In another terminal, configure and launch the web app:

```sh
cd frontend/teampulse-web
cp .env.example .env
npm install
npm run dev
```

The Vite development URL is `http://localhost:5173`. The frontend `.env.example` sets `PUBLIC_IDENTITY_API_URL` through `PUBLIC_NOTIFICATION_API_URL` to local services on ports 8081–8086. These API origins are public client configuration, not secrets. Do not edit or build `frontend/teampulse-stencil-ui` as part of this setup unless separately needed; it is a separate component library.

## 7. OpenAPI, verification, and basic usage

With each service running, its local Swagger UI is available at:

- Identity: `http://localhost:8081/swagger-ui/index.html`
- Habit: `http://localhost:8082/swagger-ui/index.html`
- Challenge: `http://localhost:8083/swagger-ui/index.html`
- Event Tracking: `http://localhost:8084/swagger-ui/index.html`
- Insight: `http://localhost:8085/swagger-ui/index.html`
- Notification: `http://localhost:8086/swagger-ui/index.html`

Each service also serves `/v3/api-docs` and `/v3/api-docs.yaml`. Swagger UI can describe and send an existing Bearer token; it does not issue tokens or bypass authorization.

### Load the local demo accounts into Identity PostgreSQL

Identity Flyway migrations seed the synthetic employee/team records, but they do not create login passwords. Use the Identity Service's explicit, opt-in credential bootstrap to generate BCrypt password hashes and persist the demo login credentials in the PostgreSQL database configured by the local profile.

Run this from the repository root:

```sh
cd backend/identity-service
set -a
source ../../.env
set +a
SPRING_PROFILES_ACTIVE=local mvn \
  -Dspring-boot.run.main-class=com.teampulse.identity.bootstrap.IdentityCredentialBootstrapApplication \
  -Dspring-boot.run.arguments=--teampulse.identity.credentials-bootstrap.enabled=true \
  spring-boot:run
```

The bootstrap uses the local Identity datasource settings from `.env` (normally the `teampulse_identity` database on `localhost:5435`). It is a one-time, explicit operation; no manual SQL or plaintext-password `psql` insert is required.

On success, the bootstrap also writes the generated username/password pairs to `backend/identity-service/secure-output/teampulse-demo-credentials.txt`. This directory is ignored by Git and the output file is created with restricted permissions. Open it locally to retrieve the demo logins; never paste its contents into source control, documentation, logs, screenshots, chat, or a recording. The bootstrap refuses to overwrite an existing final credential file. If the file already exists, use the credentials already generated rather than deleting it or rerunning the bootstrap.

Then sign in through the web app at `http://localhost:5173/login`. From the UI, create a private habit, optionally share allowed fields with a team, join a challenge, and log an activity. Some cross-service/event-fed views may remain incomplete because local routing and consumer paths are not a full cloud deployment.

## 8. Shutdown and cleanup

Stop local JVM processes and Compose infrastructure:

```sh
scripts/local/stop-services.sh
docker compose down
```

`docker compose down` stops and removes the containers/network while preserving named data volumes. Do not add `-v` for normal shutdown. Deleting persistent volumes is a destructive reset and is not part of routine cleanup; back up or explicitly confirm data disposal before any such action.

## 9. Troubleshooting

| Symptom                                                 | Checks                                                                                                                                                                                                                                                                                                                            |
| ------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Compose reports missing variables                       | Confirm root `.env` exists, is based on `.env.example`, and contains the variable names consumed by Compose. Do not rename required variables without updating configuration.                                                                                                                                                     |
| Port already allocated                                  | Check the listed database/API ports with `lsof -nP -iTCP:<port> -sTCP:LISTEN`; stop only the conflicting process you own or choose a supported `*_HOST_PORT` override in `.env`.                                                                                                                                                  |
| PostgreSQL authentication/database error                | Verify the matching DB username/password/host-port in `.env`; ensure you use the service's database name from the table. Existing named-volume initialization values do not change automatically when the environment password changes—use the original local credentials or perform a deliberate local-only credential recovery. |
| Connection refused to PostgreSQL                        | Check `docker compose ps` and logs for the relevant container; wait for its health check before launching Spring Boot. The application connects to `localhost:<mapped-port>` from the host JVM.                                                                                                                                   |
| Docker works but Podman Compose fails                   | Check the installed Compose provider/version and port-forwarding support. Root Compose binds loopback ports; this hybrid flow expects the local JVM to reach those ports through the host.                                                                                                                                        |
| Start script cannot find Java/JAR/port                  | Verify JDK 21, Maven build completion, output under each service `target/`, `.env` presence, and free application ports 8081–8086.                                                                                                                                                                                                |
| Insight reports table not found                         | Start DynamoDB Local and run `scripts/local/init-dynamodb.sh`; verify `DYNAMODB_ENDPOINT` and the `INSIGHT_DYNAMODB_TABLE` name match the application profile.                                                                                                                                                                    |
| LocalStack/event processing unavailable                 | Check the LocalStack health status and port 4566, then inspect `docker compose logs localstack`. Verify region, event/SQS endpoints, and local queue variables. Production AWS routes/Lambda are not supplied by LocalStack.                                                                                                      |
| Login fails                                             | Ensure the Identity service completed Flyway migrations and demo credential bootstrap, use only the generated local credentials, and keep the local JWT issuer/audience/secret consistent. A local token utility exists for synthetic service-only tests; it is not an HTTP endpoint.                                             |
| Swagger page loads but an API operation returns 401/403 | Obtain a valid local token and authorize it in Swagger. The service's existing roles/ownership checks still apply; a green Swagger page does not mean business routes are public.                                                                                                                                                 |

## Compose validation without starting infrastructure

To check the root Compose interpolation and rendered configuration without creating or stopping containers, run from the repository root:

```sh
docker compose --env-file .env.example config --quiet
```

This validates the checked-in example values only. It does not verify that local ports are free or that containers can start.

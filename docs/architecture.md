# TeamPulse Architecture Overview

## Purpose and product outcomes

TeamPulse supports employee wellness habits and team engagement while keeping individual wellness records private. The implementation focuses on owned habit records, explicit team sharing, activity completion, team challenges, insights, and notification preferences. Manager access to individual wellness histories is not implied by role; team insight endpoints return aggregates and apply cohort suppression.

## Implementation status

The repository contains six independent Spring Boot services and a SvelteKit web application. A Recommendation Microservice does not exist in this repository and is pending; no API, persistence model, or AWS workload is specified for it. AWS deployment details in the network document are based only on facts provided with this documentation request where noted; the repository contains no resource inventory or infrastructure-as-code state.

## Service boundaries

| Service        | Implemented responsibility                                                                                                     | Persistence and boundaries                                                                                                                                                                               |
| -------------- | ------------------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Identity       | Employee credentials, roles, teams, memberships, username/password login, HS256 token issuance, and identity lifecycle events. | Own PostgreSQL database; the service is the identity and membership authority. The organization IdP/directory integration is not configured.                                                             |
| Habit          | Employee-owned private habits and explicit field-limited team sharing.                                                         | Own PostgreSQL database and event outbox. In deployed profiles, shared access uses a synchronous authorization call to Identity and fails closed; local/test profiles use synthetic membership mappings. |
| Challenge      | Team challenge definitions, participation/consent, score projections, badges, and team-progress responses.                     | Own PostgreSQL database. Activity score processing is invoked by code-level event handling; no deployed EventBridge consumer route is evidenced in this repository.                                      |
| Event Tracking | Employee-owned activity completions, idempotency, and streak state.                                                            | Own PostgreSQL database. Streak calculation is part of the completion transaction, not a separate deployed event consumer.                                                                               |
| Insight        | Employee-private insight reads and privacy-suppressed team aggregates.                                                         | Own DynamoDB table/projection model. It has projector logic, but no deployed AWS event consumer route is evidenced.                                                                                      |
| Notification   | Employee-owned preferences and notification history, with local-only simulation support.                                       | Own PostgreSQL database. There is no production provider or complete producer-to-delivery event path.                                                                                                    |
| Recommendation | **Pending / absent.**                                                                                                          | No code, API, database, or runtime is present.                                                                                                                                                           |

## Request and event interactions

The browser frontend reads one public API origin per service from `PUBLIC_*_API_URL` and sends REST requests with a Bearer access token after login. Local origins are `localhost:8081` through `localhost:8086`. The current client keeps the token in memory and mirrors it to browser `sessionStorage` for reload restoration. This differs from the memory-only frontend proposal in ADR 0004 and should receive explicit security review; this documentation task does not change token storage. No service-discovery implementation is present. Production API Gateway route names, path rewrites, service target ports, and public OpenAPI URLs were not available in the repository and must not be inferred.

Identity issues short-lived HS256 JWTs. Backend resource servers validate issuer, audience, timestamps, required claims, and roles; each business service applies its own resource authorization. Habit's live Identity membership authorization is the explicit synchronous service-to-service REST interaction for shared-habit access. Other source code and contracts favor asynchronous events.

The transactional outbox and publisher code exists in Identity, Habit, Challenge, and Event Tracking. LocalStack provides local EventBridge/SQS routes and local queue workers for selected consumers. That local transport setup is not production deployment evidence. In particular:

- Identity publishes membership/deactivation lifecycle events; Habit contains membership-removal handling, while the deactivation handler is blocked by an incompatible event shape.
- Habit publishes content-minimized create/share/delete lifecycle events. Event Tracking and Insight have projector logic for selected habit metadata.
- Event Tracking publishes completion and streak events. Challenge has scoring logic; Insight has projection logic.
- Challenge publishes participation, progress, and badge events. Insight has projection logic.
- Notification can process an approved notification-request envelope in code, but no current producer emits that event and no production provider is implemented.
- No complete deployed EventBridge rule, target, Lambda runtime, or AWS consumer integration is evidenced by repository configuration. `TeamInsightUpdated` publication is not implemented.

The detailed producer/consumer status is maintained in [the event integration assessment](architecture/event-integration-assessment.md) and [event catalog](architecture/event-catalog.md); where they conflict, current service code and the assessment's status table take precedence over proposed contract wording.

## Persistence and privacy

| Store      | Services                                                 | Ownership and local/cloud notes                                                                                                                                                                                                                                   |
| ---------- | -------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| PostgreSQL | Identity, Habit, Challenge, Event Tracking, Notification | Each service owns its database/schema and migrations. Root Compose provisions separate local PostgreSQL containers/databases. In a cloud environment, physical RDS topology is not established by this repository; no service may write another service's tables. |
| DynamoDB   | Insight                                                  | Insight owns its table and uses `PK`/`SK` keys. DynamoDB Local is included in root Compose. A live AWS table and its IAM policy are not verifiable from repository content.                                                                                       |

Private records are scoped to the authenticated employee. Sharing must be explicit and limited to approved habit fields. Manager analytics are team-level aggregates with suppression below the configured cohort minimum; they do not return member-level wellness rows. Admin identity/configuration access does not grant wellness-record access. Logs and notifications should not carry sensitive habit content, bearer tokens, or credentials. See [security and privacy](architecture/security-and-privacy.md).

## Technology

- Backend: Java 21, Spring Boot 3.5.7, Spring Security, Springdoc OpenAPI, Maven, Flyway, PostgreSQL/JPA, AWS SDK.
- Insight persistence: AWS SDK DynamoDB client and DynamoDB Local for development.
- Frontend: SvelteKit, Svelte 5, TypeScript, Vite; Stencil Web Components are a separate reusable UI library.
- Local infrastructure: Docker Compose-compatible PostgreSQL, DynamoDB Local, LocalStack (EventBridge and SQS).

## AWS deployment status and assumptions

The repository's [AWS manual deployment document](architecture/aws-manual-deployment.md) is a plan, not evidence of live resources. The network guide records the deployment facts explicitly supplied for this work—region `ap-south-1`, API Gateway to ALB over HTTP on port 80, ECS tasks in application subnets with public IP assignment enabled, RDS in private data subnets, and AWS Amplify frontend hosting—separately from repository-verified implementation. Exact VPC CIDR, subnet IDs/route-table associations, ALB target groups, API Gateway routes, security-group rules, and AWS inventory are not present in the workspace.

Do not infer CloudFront, Lambda deployment, HTTPS listener on the ALB, autoscaling, or direct public backend routes. No Recommendation workload is deployed from this repository.

## Repository map

- `backend/`: six separately versioned Spring Boot Maven applications.
- `frontend/teampulse-web/`: SvelteKit web application.
- `frontend/teampulse-stencil-ui/`: reusable Stencil components; outside the requested implementation scope.
- `scripts/local/`: local build, start, stop, health-check, and DynamoDB table initialization scripts.
- `docs/architecture/` and `docs/decisions/`: service boundaries, privacy, event contracts, and decision records.

See the [root README](../README.md), [API documentation](api-documentation.md), [network architecture](network-architecture.md), and [local setup](local-setup.md).

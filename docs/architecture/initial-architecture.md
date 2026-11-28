# TeamPulse initial architecture plan

**Status:** Proposed baseline; see Milestone 1.1 contract documents for review
**Scope:** Planning only. No application services, frontend, or AWS resources are implemented by this document. AWS provisioning is planned as a documented manual process in the AWS Management Console.

## Goals and guardrails

TeamPulse should help employees form healthy habits and join team challenges without broadly exposing personal wellness information. The system should support employee and manager experiences, while keeping authorization and privacy decisions enforced by backend services.

Guiding constraints:

- Personal wellness data is private to the employee by default.
- Sharing is explicit and limited to the information needed for a team feature.
- Manager access to individual wellness records is not implied by a manager role. Manager analytics should be aggregate-only until a visibility policy is approved.
- Backend APIs are the security boundary; hiding UI controls is not authorization.
- Each service owns its APIs and data. Cross-service communication must use documented APIs or events, not direct writes to another service's tables.
- Prefer a small working vertical slice before broad service scaffolding or infrastructure automation.

## Proposed monorepo structure

```text
.
├── AGENTS.md
├── .github/
│   ├── copilot-instructions.md
│   └── workflows/                  # CI workflows, introduced with buildable code
├── backend/
│   ├── identity-service/           # Authentication integration and role-based access
│   ├── habit-service/              # Private and explicitly shared wellness goals
│   ├── challenge-service/          # Team challenges, standings, badge rules
│   ├── event-tracking-service/     # Activity completion, event intake, streaks
│   ├── insight-service/            # Authorized individual and team analytics
│   └── notification-service/       # Reminders, challenge updates, milestones
├── docs/
│   ├── architecture/
│   ├── decisions/
│   └── runbooks/                   # Added as operational procedures are defined
├── frontend/
│   └── teampulse-web/
│       └── src/
│           ├── lib/components/     # Shared tables, progress visuals, charts
│           └── routes/             # Challenges, habits, analytics, admin, dashboards
├── scripts/                        # Small, documented developer helpers
└── tests/
    └── e2e/                        # Playwright browser tests
```

AWS resource configuration and the ordered manual deployment procedure belong in [the AWS manual deployment plan](aws-manual-deployment.md), not in infrastructure-as-code files. Terraform is an optional future enhancement and is outside the current implementation scope.

Milestone 1.1 contracts and controls are documented in [service boundaries and data ownership](service-boundaries-and-data.md), [event catalog](event-catalog.md), [security and privacy](security-and-privacy.md), [frontend and end-to-end workflow](frontend-and-workflow.md), and the [first vertical slice specification](first-vertical-slice.md). The proposed shared-habit extension is documented separately in [the shared-habit foundation](shared-habit-foundation.md) and is not implemented. No OpenSpec directory or configuration is present; these documents remain Markdown and no OpenSpec tooling is assumed.

Each Java service should follow the conventional Spring Boot layout (`src/main/java`, `src/main/resources`, and `src/test/java`). Frontend route files should follow SvelteKit's file-based routing conventions; reusable components and typed client utilities belong under `src/lib`. The exact per-service package and module structure should be set when the first service is approved, rather than copied as empty boilerplate six times.

## Service responsibilities and initial boundaries

| Service        | Proposed responsibility                                                                             | Privacy/security note                                                                                                                                                                                            |
| -------------- | --------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Identity       | Employee username/password authentication, identity claims, roles, and authorization policy support | Identity Service owns credential verification, token issuance, and employee lifecycle; role and team authorization is enforced by backend APIs.                                                                  |
| Habit          | Create and manage employee-owned private goals and explicit per-team field shares                   | Sharing is a proposed, unimplemented extension; Manager reads require current team membership, and do not imply team ownership or private access. See the [shared-habit foundation](shared-habit-foundation.md). |
| Challenge      | Manage team challenges, standings, leaderboard rules, and badge eligibility                         | Publish only fields permitted by the challenge's approved visibility rules.                                                                                                                                      |
| Event Tracking | Record activity-completion events and maintain streak-related state                                 | Define idempotency, event validation, and retention before accepting production events.                                                                                                                          |
| Insight        | Produce individual and team views from authorized data                                              | Use team aggregates by default; do not make personal wellness details discoverable to managers without policy approval.                                                                                          |
| Notification   | Deliver opted-in reminders, challenge updates, and milestone messages                               | Minimize message contents and avoid including sensitive wellness details in email or push notifications.                                                                                                         |

All six services remain independently owned backend microservice boundaries and target deployable units. Implementation and release work can be incremental; sequencing does not authorize merging or renaming services. ECS task counts and independent autoscaling can be tuned as requirements become known. See the [service boundary and data contracts](service-boundaries-and-data.md).

## Proposed system shape

1. Employees and managers use the SvelteKit web application. Role-aware navigation improves usability, while service APIs independently authorize every request.
2. The frontend calls backend APIs through a documented HTTPS entry point. The proposed AWS ingress is an Application Load Balancer routing to ECS services in private application subnets.
3. ECS services use service-specific task roles and Secrets Manager for runtime secrets. They access data only through narrowly scoped security groups and IAM permissions.
4. PostgreSQL on RDS and DynamoDB have proposed service owners and access patterns in the [data ownership matrix](service-boundaries-and-data.md). Physical RDS topology, capacity, and retention values remain environment decisions.
5. EventBridge carries the versioned domain contracts in the [event catalog](event-catalog.md). Service-owned Lambda handlers process events and write only their owning service's data, as proposed in [ADR 0005](../decisions/0005-event-processing-ownership.md).
6. CloudWatch provides logs, metrics, alarms, and operational visibility. Logs and dashboards must avoid leaking personal wellness data.
7. AWS resources will be created and configured manually in the AWS Management Console following the dependency order and security checklist in [the AWS manual deployment plan](aws-manual-deployment.md). Do not create Terraform files, modules, or other infrastructure-as-code configurations for the current implementation. Terraform may be considered later as an optional enhancement after explicit approval.

### Frontend delivery and HTTPS

The proposed resolution is a static client-rendered SvelteKit shell in private S3 behind CloudFront with Origin Access Control. Authenticated data loads from APIs after sign-in; S3 website hosting does not execute server routes or provide the required HTTPS path by itself. Domain/certificate setup remains to be approved. See [ADR 0004](../decisions/0004-static-sveltekit-frontend.md) and the [frontend/workflow plan](frontend-and-workflow.md).

## Frontend application plan

- Use SvelteKit, TypeScript, and Svelte 5 runes.
- Use a static client-rendered shell on S3/CloudFront; browser calls go to a separate HTTPS ALB API origin. Username/password login, in-memory token handling, and cache rules are in [the frontend plan](frontend-and-workflow.md).
- Provide employee and manager dashboards and role-based navigation. Authorization decisions remain server-side.
- Add file-based routes for challenges, personal habits, analytics, and admin views; admin access and its exact functions need definition.
- Build only reusable components that have real consumers: leaderboard table, progress ring, progress card, and trend chart.
- Implement reactive search and filters for activity type, challenge status, and date range with explicit loading, empty, error, and unauthorized states.
- Decide static versus server rendering, browser/API authentication, and API error/session behavior before implementation.

## Development tools and versions

Use the following as a starting compatibility baseline, then pin exact patch versions and container image digests (where applicable) in the first buildable milestone. Verify current vendor support and compatibility at that time; this plan does not assert that a toolchain has been installed or tested.

| Tool                               | Proposed baseline                                                                 | Use                                                                                                       |
| ---------------------------------- | --------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------- |
| Git                                | Current supported release                                                         | Version control and branch workflow                                                                       |
| JDK                                | Java 21 LTS                                                                       | Spring Boot services and tests                                                                            |
| Spring Boot                        | 3.x, compatible with Java 21                                                      | Backend application framework                                                                             |
| Spring Security                    | Version managed by Spring Boot                                                    | JWT resource-server validation and API authorization                                                      |
| Node.js                            | 22 LTS                                                                            | SvelteKit tooling and Playwright                                                                          |
| npm                                | Version bundled with the selected Node.js release                                 | Frontend dependency management; choose one package manager and commit its lockfile                        |
| SvelteKit / Svelte                 | SvelteKit with Svelte 5                                                           | Web routes, server/client boundary, runes                                                                 |
| TypeScript                         | Version supported by the selected SvelteKit release                               | Frontend type checking                                                                                    |
| PostgreSQL                         | Supported major version selected for RDS/local parity                             | Relational persistence                                                                                    |
| Docker Engine/Desktop              | Current supported release with Compose v2                                         | Reproducible local dependencies and containers                                                            |
| AWS CLI                            | AWS CLI v2 (optional)                                                             | Read-only inspection/troubleshooting if approved; AWS resource provisioning is via the Management Console |
| GitHub Actions                     | Hosted runners and pinned third-party action revisions                            | CI, introduced with buildable code                                                                        |
| JUnit 5 / Mockito / Testcontainers | Versions managed by the selected Spring Boot dependency management where possible | Backend unit and integration testing                                                                      |
| Playwright                         | Version pinned in the frontend lockfile                                           | Browser-level end-to-end testing                                                                          |

No package installation is required for this documentation milestone. Avoid selecting exact versions until service/framework compatibility and current support can be checked together. AWS Management Console access in an authorized account is required for the planned manual infrastructure milestone. Terraform is not a current toolchain requirement; it is an optional future enhancement only.

## Local development strategy

Start with a lightweight hybrid workflow rather than requiring every service to run in containers:

- Run PostgreSQL and DynamoDB Local in Docker Compose when persistence work begins.
- Run the selected Spring Boot service and SvelteKit app locally for fast edit/test feedback; build and run containers in a later containerization milestone.
- Add LocalStack only if EventBridge/Lambda behavior must be exercised locally and the value outweighs its resource and setup cost. Otherwise keep cloud-specific integration behind a small boundary and test event handling with focused tests.
- Use non-production seed data only. Keep secrets in ignored local environment files or a local secret manager; provide examples with placeholders, never real values.
- Document one-command startup, health checks, reset/seed behavior, and cleanup when the first runnable slice is implemented.
- Use Testcontainers for integration tests that need real PostgreSQL behavior; keep unit tests independent of Docker.

## Key decisions and open requirements

These are not settled by the case study prompt and should be agreed before their dependent implementation:

1. **Authentication:** Review credential policy/abuse controls, issuer/audience configuration, token expiry/revocation behavior, and provisioning source; see [ADR 0003](../decisions/0003-identity-and-authorization.md).
2. **Privacy approvals:** Approve the proposed shared-field allow-list, `k >= 5` team aggregation floor, reporting windows, challenge leaderboard visibility, retention, consent withdrawal, and data deletion policy.
3. **Data operations:** Approve physical RDS topology, PostgreSQL/DynamoDB sizing, backup/recovery targets, event/projection retention, and replay/rebuild procedure.
4. **Event operations:** Approve bounded EventBridge retry values, dead-letter retention/replay authority, schema compatibility windows, and publisher/consumer deployment ownership.
5. **Frontend/session:** Approve the static SPA, domain/certificate, CORS allow-list, CSP, and token/session expiry behavior; see [ADR 0004](../decisions/0004-static-sveltekit-frontend.md).
6. **Product rules:** Define challenge time zones/tie rules, activity validation/source, badge rules, notification channels/localization/quiet hours, and employee consent wording.
7. **Operations:** Approve AWS account/region, CIDRs, availability/recovery targets, capacity/cost bounds, alert ownership, and manual deployment evidence.

## Incremental implementation roadmap

Each milestone should have an explicit acceptance check and remain small enough to review independently. The roadmap does not authorize implementation beyond the current foundation without approval.

| Milestone                               | Outcome                                                                                                                                                                      | Verification gate                                                                                                          |
| --------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------- |
| 0. Repository foundation (current)      | Contributor instructions, privacy/architecture plan, ADR, README, and ignore rules                                                                                           | Review Git diff; verify no generated application or infrastructure code and no secrets                                     |
| 1.1. Architecture contracts (current)   | Review proposed six-service boundaries, JWT authorization, APIs/data/events, privacy matrix, static frontend, workflow, and first-slice specification                        | Owners approve open questions; contract/security review complete; no application or infrastructure code in this milestone  |
| 1.2. Toolchain and environment approval | Pin supported tool versions and define local database/test setup and API/event compatibility rules                                                                           | Versions documented and available locally/CI                                                                               |
| 2. First vertical slice                 | A minimal authenticated path for an employee to create/read a private habit, with authorization and persistence                                                              | Backend unit/integration tests; frontend checks; manual/API flow confirms private-by-default access                        |
| 3. Team sharing and challenge slice     | Implement explicitly shared goals using the reviewed [shared-habit foundation](shared-habit-foundation.md), then add challenge/leaderboard flow                              | Membership, owner-consent, field allow-list, revoke, and privacy tests pass; challenge rules covered                       |
| 4. Event and insight slice              | Idempotent completion events, streak update, and privacy-safe team aggregation                                                                                               | Event replay/idempotency tests; aggregation and authorization tests                                                        |
| 5. Notifications                        | One opted-in milestone or challenge notification path                                                                                                                        | Preference/consent, duplicate delivery, and sensitive-content checks                                                       |
| 6. Local environments and containers    | Documented Compose environment for selected dependencies and container images for approved services                                                                          | Fresh-clone startup, health checks, and integration tests succeed                                                          |
| 7. CI and quality gates                 | GitHub Actions for formatting/type checks, backend/frontend tests, and container checks                                                                                      | CI succeeds on a clean pull request; actions and permissions are least-privilege                                           |
| 8. AWS foundation                       | Manually provision the segmented VPC, ingress, ECS/ECR, RDS/DynamoDB, IAM, eventing, secrets, and monitoring in the AWS Management Console, following the documented runbook | Console configuration reviewed against the security checklist; deployment to an authorized non-production account verified |
| 9. Production readiness                 | Scaling, dashboards/alarms, backup/restore, retention, incident procedures, and end-to-end coverage                                                                          | Recovery/security review and documented operational acceptance                                                             |

## Recommended next milestone

Review the proposed Milestone 1.1 contracts and resolve the remaining approvals. Then implement the [first private-habit vertical slice](first-vertical-slice.md); this establishes auth context, Habit Service ownership, PostgreSQL persistence, and access tests without scaffolding all six services at once. AWS console provisioning follows the manual runbook at the AWS foundation milestone; Terraform remains out of scope unless separately approved as a future enhancement.

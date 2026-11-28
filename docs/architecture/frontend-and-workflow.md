# TeamPulse frontend architecture and end-to-end workflow

**Status:** Proposed Milestone 1.1 design; IdP/domain/privacy approvals remain open.

## Frontend rendering and hosting decision

- Build a static SvelteKit application shell using SvelteKit's static adapter, Svelte 5, and TypeScript. Authenticated dashboard data is fetched after the app loads; do not render employee/team wellness records into static artifacts.
- Use S3 as a private static asset origin and CloudFront with Origin Access Control and HTTPS. Configure the distribution's SPA fallback so direct route loads resolve to the static shell. Keep API traffic on a separate HTTPS API hostname routed to the ALB; do not cache API responses at CloudFront.
- This fits the assignment's S3 frontend hosting requirement and HTTPS requirement without a server-side SvelteKit runtime. If a later feature requires server-side rendering or SvelteKit server endpoints, re-review hosting instead of silently relying on S3 to execute server code.
- Because static pages cannot hold a server session, the browser submits username/password credentials to Identity Service `POST /v1/auth/login`. The browser holds only the short-lived API access token in memory and sends it as a bearer token. Do not place credentials or tokens in browser storage, URLs, static files, or logs. On reload, the user signs in again; on API `401`, clear the session and return to login.
- This SPA token approach has an XSS exposure trade-off compared with a server-side session/BFF. Apply a strict Content Security Policy, avoid unsafe inline script, escape untrusted content, and keep dependencies minimal. Credential handling and API requests must use HTTPS in production.

## Routes and role-aware UX

Proposed SvelteKit file-based routes:

| Route                                         | Audience and behavior                                                                                      |
| --------------------------------------------- | ---------------------------------------------------------------------------------------------------------- |
| `/login`                                      | Public username/password sign-in page; never place credentials or tokens in route parameters.              |
| `/dashboard`                                  | Employee's personal summary, own habits, streaks, and joined challenge progress.                           |
| `/habits` and `/habits/[habitId]`             | Employee-owned private habits; explicit sharing controls; show shared fields only when permitted.          |
| `/challenges` and `/challenges/[challengeId]` | Challenge discovery/details, join/leave, and employee-eligible leaderboard.                                |
| `/analytics`                                  | Employee-only personal trends and history.                                                                 |
| `/manager` and `/manager/analytics`           | Manager dashboard and aggregate team insights only, subject to team authorization and privacy suppression. |
| `/admin` and `/admin/employees`               | Admin identity/configuration actions only; no wellness record browsing.                                    |

Use a shared route layout to check login and role claims for navigation, and implement reusable leaderboard, progress ring, progress card, and trend-chart components. Svelte 5 runes (`$state`, `$derived`, and narrowly scoped `$effect`) keep search, activity-type/challenge-status filters, and date-range selection reactive. Fetch data through typed API functions and handle loading, empty, stale/pending, unauthorized, and error states explicitly. Route checks improve UX only; every backend API repeats authorization.

## Browser-to-API behavior and caching

- Use a configured API base URL on the approved HTTPS API origin. Allow CORS only from the production CloudFront origin and explicitly approved local development origins. Do not allow wildcard origins with credentials.
- Send bearer access tokens only over HTTPS. API requests carrying personal or team-specific information return `Cache-Control: private, no-store`; do not store API results in a service-worker cache, shared browser cache, or CloudFront. Do not cache personalized manager aggregates as public data.
- CloudFront may cache immutable, content-hashed static assets. Keep `/api/*` on the separate ALB hostname or explicitly disable caching for that path if a single domain is later chosen.
- Use consistent `application/problem+json` error responses. Map `401` to re-authentication, `403` to an access-denied state, non-disclosing `404` to unavailable resources, `409` to duplicate/state conflict, and `5xx` to a retry-safe error. Never show stack traces, private resource existence, or sensitive payloads in client messages.
- For completion/participation POSTs, send a stable idempotency key and correlation ID. On asynchronous updates, display a pending state and refresh via an authorized API rather than assuming EventBridge processing is immediate.

## End-to-end workflow and service ownership

The sequence below is asynchronous after the source service commits. Each Lambda handler is part of the consuming microservice (for example, Challenge Service's progress processor). It applies that service's domain logic and may write only that service's own store. No handler writes another service's PostgreSQL or DynamoDB data, and no routine service-to-service synchronous call is required.

```mermaid
sequenceDiagram
    autonumber
    actor Employee
    participant Web as SvelteKit static app (S3/CloudFront)
    participant Identity as Identity Service
    participant Habit as Habit Service
    participant Challenge as Challenge Service
    participant Events as Event Tracking Service
    participant Bus as EventBridge
    participant EventLambda as Event Tracking Lambda
    participant ChallengeLambda as Challenge Lambda
    participant InsightLambda as Insight Lambda
    participant NotifyLambda as Notification Lambda
    participant Insight as Insight Service
    participant Notify as Notification Service
    actor Manager

    Employee->>Web: Enter username and password
    Web->>Identity: POST /v1/auth/login
    Identity-->>Web: Short-lived API access JWT
    Web->>Identity: GET /v1/me (Bearer JWT)
    Identity-->>Web: Employee ID, roles, current team IDs
    Web->>Habit: GET /v1/habits
    Habit-->>Web: Own private/shared habits only
    Web->>Challenge: GET /v1/challenges
    Challenge-->>Web: Eligible challenge catalog
    Web->>Challenge: GET /v1/me/challenges and /v1/challenges/{id}/team-progress
    Challenge-->>Web: Own progress and privacy-safe team aggregate
    Web-->>Employee: Display personal goals and team progress
    Employee->>Web: Create a private wellness habit
    Web->>Habit: POST /v1/habits
    Habit->>Habit: Set owner from JWT; persist private habit
    Habit->>Bus: HabitCreated.v1 (outbox publisher)
    Bus-->>EventLambda: Route HabitCreated to owner-reference projection
    EventLambda->>Events: Store only habitId/ownerEmployeeId/status in Event Tracking's own data
    Bus-->>InsightLambda: Route HabitCreated to owner-private/share-count projection
    InsightLambda->>Insight: Update Insight-owned employee projection
    Employee->>Web: Join a challenge
    Web->>Challenge: POST /v1/challenges/{id}/participations
    Challenge->>Challenge: Verify role, team, status; persist participation
    Challenge->>Bus: ChallengeJoined.v1 (outbox publisher)
    Challenge->>Bus: NotificationRequested.v1 (if confirmation is opted in)
    Bus-->>InsightLambda: Route ChallengeJoined
    InsightLambda->>Insight: Update Insight-owned projection
    Bus-->>NotifyLambda: Route NotificationRequested
    NotifyLambda->>Notify: Store/dispatch opted-in confirmation request
    Web-->>Employee: Show joined/pending progress state
    Employee->>Web: Submit activity completion
    Web->>Events: POST /v1/activity-completions (Bearer JWT, idempotency key)
    Events->>Events: Validate self identity; persist completion + outbox
    Events->>Bus: ActivityCompleted.v1 (outbox publisher)
    Bus-->>EventLambda: Route ActivityCompleted
    EventLambda->>Events: Update Event Tracking-owned streak state idempotently
    Events->>Bus: StreakUpdated.v1
    Events->>Bus: NotificationRequested.v1 (if milestone is opted in)
    Bus-->>ChallengeLambda: Route ActivityCompleted
    ChallengeLambda->>Challenge: Verify own enrollment/rule; update Challenge-owned progress and badge state
    Challenge->>Bus: ChallengeProgressUpdated.v1 and optional BadgeAwarded.v1
    Challenge->>Bus: NotificationRequested.v1 (if participant message is opted in)
    Bus-->>InsightLambda: Route completion, streak, progress, and badge events
    InsightLambda->>Insight: Update only Insight-owned employee/team projections
    Insight->>Bus: TeamInsightUpdated.v1 only after privacy suppression passes
    Bus-->>NotifyLambda: Route NotificationRequested and approved TeamInsightUpdated
    NotifyLambda->>Notify: Check preferences/consent/quiet hours; store delivery state
    Notify-->>Employee: Generic reminder or milestone message
    Manager->>Web: Open manager analytics
    Web->>Insight: GET /v1/teams/{teamId}/insights (Manager JWT)
    Insight->>Insight: Verify team role; return aggregate only if k-threshold passes
    Insight-->>Web: Team aggregate or suppressed result; no employee rows
    Web-->>Manager: Display team-level aggregate trends only
```

### Workflow privacy and consistency guarantees

- The employee ID is derived from the validated JWT, not accepted from the completion request body. Habit Service returns only the caller's own private data and explicitly shared fields. Event Tracking validates an optional habit reference against its event-fed owner index; until `HabitCreated` is projected it returns a retryable response, and `HabitDeleted` retires the reference.
- Challenge Service is authoritative for join state, eligibility, scoring, and badges; a user-supplied challenge ID cannot make an activity eligible.
- EventBridge event identifiers and correlation IDs support tracing and idempotent retries. Cross-service processing is eventually consistent; no distributed database transaction is implied.
- Lambda handlers are service-owned event consumers with distinct least-privilege AWS roles. Event Tracking updates its streak store; Challenge updates its progress/badge store; Insight updates its projections; Notification updates delivery state. No Lambda bypasses service ownership.
- Insight creates manager views only from approved team-shared or challenge-derived inputs, suppresses small cohorts, and never returns employee-level rows to manager APIs. Personal insight endpoints remain employee-self-only.
- Notification messages use approved generic templates and opt-in settings; do not include private habit titles, raw activity details, streak counts, or health notes by default.

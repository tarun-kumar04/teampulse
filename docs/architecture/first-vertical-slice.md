# TeamPulse first vertical slice: employee-private habits

**Status:** Contract approved for Milestone 2 implementation.
**Purpose:** Prove authentication context, owner authorization, and PostgreSQL persistence without pre-building all six services.

## Slice boundary

- Implement only the minimum Habit Service API and data model needed for an employee to create, list, retrieve, update, and delete their own private habit. Preserve the planned Identity, Challenge, Event Tracking, Insight, and Notification service boundaries for later slices; do not merge them into the Habit Service.
- Use Java 21, Spring Boot 3.x, Spring Security JWT resource-server validation, and PostgreSQL. Use the existing proposed local development approach (service run locally, PostgreSQL in Docker Compose/Testcontainers) rather than starting AWS infrastructure.
- The Habit Service owns its PostgreSQL schema/credential. Owner identity is derived from the validated JWT; there are no cross-service database writes or dependencies in this slice.
- Do not add DynamoDB or EventBridge to this first slice. The service and `HabitCreated.v1` contract remain compatible with later event publication; add an outbox/publisher when the event-consumer milestone is implemented.

## Development and test authentication context

This slice predates the implemented Identity Service username/password login. The current frontend signs in through `POST /v1/auth/login`; it does not accept a manually pasted development JWT. The service and data boundaries below are unchanged.

- Automated authorization tests may use Spring Security test JWT principals for role/claim scenarios and signed JWT fixtures to verify issuer, audience, signature, and expiry validation.
- For a local manual API demonstration, a test-only local issuer may still generate short-lived signed JWTs for synthetic employee IDs. Its signing key comes from an ignored local environment setting, is never committed, and the development issuer is refused outside explicit `local`/`test` profiles. Do not add a publicly reachable `/dev/token` endpoint or accept unsigned tokens.
- Identity issues HS256 tokens and each service explicitly validates HS256. Development/test and production use separate signing secrets; startup must fail closed if development signing is enabled in a deployed profile.
- The local substitute remains limited to focused API/test scenarios; it does not replace Identity Service authentication in the frontend or change Habit Service ownership and owner-ID authorization rules.

## Proposed API and data contract

- JSON uses UTF-8. IDs are UUID strings. Timestamps are ISO 8601/RFC 3339 UTC instants (`...Z`). Unknown request fields are rejected. Never accept `ownerEmployeeId`, `visibility`, or `teamId` in client habit bodies.
- `POST /v1/habits`: request `title` (string, required, trimmed, 1–120 chars), `activityType` (string, required, trimmed, 1–64 chars), and `cadence` (string, required, trimmed, 1–32 chars). No enumeration is imposed in this slice. The server assigns `habitId`, `ownerEmployeeId` from the authenticated principal, `visibility=PRIVATE`, `createdAt`, and `updatedAt`. A supplied owner/team/visibility field is rejected as an unknown/prohibited field. Success is `201 Created`, includes `Location: /v1/habits/{habitId}`, and returns the Habit response below.
- `GET /v1/habits`: no query parameters are supported in this slice; any query parameter returns `400 Bad Request`. Return `200 OK` with a JSON array containing only the authenticated employee's habits, ordered by `createdAt` descending and then `habitId` ascending. An empty collection is `[]`.
- `GET /v1/habits/{habitId}`: return `200 OK` and the response below only if the authenticated employee owns the private habit. Invalid UUID path values are `400`; missing or non-owned IDs both return the same `404` Problem Details response.
- `PATCH /v1/habits/{habitId}`: partial update with one or more of `title`, `activityType`, and `cadence`, each using the same type/trim/length constraints as create. Omitted fields remain unchanged. Empty objects, explicit JSON null, and empty/whitespace-only supplied strings are `400`. Fields not listed, including ownership and visibility fields, are rejected. Only an authenticated `EMPLOYEE` owner may update; missing and non-owned IDs both return the same `404` response. Success is `200 OK` with the full updated Habit response; `updatedAt` changes and `createdAt` does not.
- `DELETE /v1/habits/{habitId}`: owner-only hard deletion for this development slice. Missing and non-owned IDs both return `404`; success is `204 No Content` with an empty body. Retention/soft-deletion policy remains unresolved for production.
- Create request example:

  ```json
  {
    "title": "Morning walk",
    "activityType": "WALKING",
    "cadence": "DAILY"
  }
  ```

- PATCH request example:

  ```json
  {
    "title": "Evening walk",
    "cadence": "WEEKDAYS"
  }
  ```

- Habit response object (returned by POST, GET-by-ID, and PATCH):

  ```json
  {
    "habitId": "123e4567-e89b-42d3-a456-426614174000",
    "ownerEmployeeId": "123e4567-e89b-42d3-a456-426614174001",
    "title": "Morning walk",
    "activityType": "WALKING",
    "cadence": "DAILY",
    "visibility": "PRIVATE",
    "createdAt": "2026-11-18T12:00:00Z",
    "updatedAt": "2026-11-18T12:00:00Z"
  }
  ```

- Validation error example (`422`; messages are generic and do not echo user-provided values):

  ```json
  {
    "type": "about:blank",
    "title": "Unprocessable Entity",
    "status": 422,
    "detail": "One or more request fields are invalid.",
    "instance": "/v1/habits",
    "errors": [{ "field": "title", "message": "must not be blank" }]
  }
  ```

- `POST` may include an optional `Idempotency-Key` header (1–128 printable ASCII characters). When supplied, repeating the same key and identical normalized request by the same employee returns the original `201` representation and `Location` without creating another row. Keys expire 24 hours after creation. Reusing an unexpired key with a different normalized request returns `409`. Deleting the associated habit also deletes its idempotency snapshot so the habit response is not retained; after deletion, reuse of that key is a new create. No key means each POST is a distinct create operation.
- Responses containing habit data, including collection and error responses for habit routes, use `Cache-Control: private, no-store`. Use `application/problem+json` for errors. Problem shape is:

  ```json
  {
    "type": "about:blank",
    "title": "Not Found",
    "status": 404,
    "detail": "Habit not found.",
    "instance": "/v1/habits/123e4567-e89b-42d3-a456-426614174000"
  }
  ```

- Error semantics: `400` malformed JSON, invalid UUID path, unknown/prohibited fields, and invalid/empty PATCH fields; `401` missing, malformed, invalid-signature, wrong-issuer/audience, expired, or otherwise invalid JWT; `403` valid authenticated `ADMIN` role attempting a Habit endpoint, or a Manager attempting a team-share mutation; `404` nonexistent and non-owned habit (same response); `409` idempotency-key conflict; `415` unsupported content type; `422` valid JSON with other constraint violations (for example fields exceeding the documented maximum; include a non-sensitive `errors` array of `{ field, message }`); `500` generic server error without exception details. Employees and Managers may use private routes only for their own records; do not disclose whether an inaccessible habit exists.
- Team-sharing endpoints are intentionally outside this slice. No other routes are implemented.

### JWT contract for this slice

- Spring Security validates a signed JWT. Required claims: `iss` exact configured local issuer, `sub` non-empty synthetic IdP subject, `aud` containing the configured API audience, `exp` and `iat` valid timestamps, `employee_id` a UUID string, and `roles` an array containing `EMPLOYEE`, `MANAGER`, and/or `ADMIN`. `team_ids` is optional and unused in this slice. Reject unsigned/`none` algorithms, absent required claims, malformed UUIDs, invalid signature, wrong issuer/audience, and expired/not-yet-valid tokens.
- Local signed-token creation is provided by a CLI utility enabled only when `SPRING_PROFILES_ACTIVE=local`; no HTTP token-minting endpoint is added. It requires a generated local-only `TEAM_PULSE_LOCAL_JWT_SECRET` of at least 32 bytes and synthetic `employee_id`/subject inputs. No secret is checked in. The application rejects the `local` profile or local issuer in non-local/deployed profiles.
- Tests use an independently configured signed test key and a test-only issuer/audience. Security tests must verify real signature and time/issuer/audience validation, not only mocked principals.

## Acceptance criteria

1. A request without a token is rejected with `401`; invalid signature, issuer, audience, required claims, or expiry is rejected. Local tokens are produced only by the profile-gated CLI; no token-minting HTTP endpoint exists.
2. Employee A can create a habit; the persisted owner is A even if the request attempts to name employee B.
3. Employee A can list and read A's habit; Employee B cannot read it or cause it to appear in B's list.
4. A manager token permits owner-scoped self-service but does not allow access to another employee's private habit or grant/revoke shares. An Admin token also does not grant wellness-record access.
5. PATCH/DELETE operations are owner-only; owner and visibility fields cannot be reassigned by a request. Missing and non-owned resources are indistinguishable `404`s.
6. Habit data persists across service restart against PostgreSQL. Tests run with Testcontainers or the documented local PostgreSQL environment; no build/test result is asserted by this specification.
7. Unit tests cover authorization and validation; integration tests cover JWT validation, database persistence, and cross-user denial.
8. Tests and fixtures use synthetic data only. Responses/logs contain no tokens or secret values.
9. API contract and database migration are reviewed before the next service consumes `HabitCreated.v1`.

## Explicitly out of scope

Team sharing, challenge creation/joining, activity completion, streaks, Insight projections, notifications, SvelteKit screens, EventBridge publication, AWS resources, and Terraform. These remain later incremental milestones and must use the contracts in the architecture documents rather than changing the service's ownership boundary. The separate [shared-habit foundation proposal](shared-habit-foundation.md) designs a future extension; it does not change or implement this private-only slice.

## Next expansion order

After this slice passes its acceptance criteria, add (1) approved Identity Service/IdP integration, (2) explicit habit sharing and its consent/revocation events, (3) Challenge Service join and progress rules, (4) Event Tracking completion/streak ownership and EventBridge delivery, (5) privacy-safe Insight projections, and (6) Notification preferences and delivery. Keep each step independently testable.

## PostgreSQL schema for this slice

The Habit Service owns both tables in its local PostgreSQL database/schema. `habits` has `habit_id UUID PRIMARY KEY`, `owner_employee_id UUID NOT NULL`, `title VARCHAR(120) NOT NULL`, `activity_type VARCHAR(64) NOT NULL`, `cadence VARCHAR(32) NOT NULL`, `visibility VARCHAR(16) NOT NULL DEFAULT 'PRIVATE' CHECK (visibility='PRIVATE')`, `created_at TIMESTAMPTZ NOT NULL`, and `updated_at TIMESTAMPTZ NOT NULL`; add an index on `(owner_employee_id, created_at DESC, habit_id ASC)`. IDs are generated by the service. No cross-service foreign keys or database access are used.

When a POST includes `Idempotency-Key`, `habit_create_idempotency` stores `(owner_employee_id UUID, idempotency_key VARCHAR(128))` as a composite primary key, plus `request_fingerprint VARCHAR(64)`, `response_json TEXT`, `location VARCHAR(200)`, `created_at TIMESTAMPTZ`, and `expires_at TIMESTAMPTZ`. These snapshots are Habit-Service-owned, are deleted when expired or when their habit is deleted, and contain the original habit response only for the documented 24-hour retry window.

# TeamPulse shared-habit foundation

**Status:** Proposed; Milestone 3.3 documentation review complete. Implementation remains pending Product, Privacy, and Security approvals.
**Scope:** Extend the existing Habit Service with explicit team shares. This is a design document only; no sharing code, migration, event publisher, or Identity Service is implemented here.

## Existing private-habit implementation and invariants

The current Habit Service is the only implemented backend service. Its private-habit slice is in `backend/habit-service` and persists the `habits` table described in the [private-habit specification](first-vertical-slice.md).

Preserve these invariants:

1. `owner_employee_id` is assigned from the validated JWT `employee_id`; request bodies cannot choose an owner.
2. The current creation endpoint creates only a private habit. The persisted V1 `visibility` is constrained to `PRIVATE`.
3. Private collection and item access is owner-scoped in repository queries. A different employee's private habit ID returns the same non-disclosing `404` Problem Details body as a nonexistent ID.
4. Private CRUD is owner-scoped. Employee and Manager principals may use self-service private-habit routes for their own records; this never widens access to another person's habit. Share grant/revoke remains Employee-only, and Admin-only principals receive no wellness access.
5. Private responses remain `Cache-Control: private, no-store`; unknown request fields and prohibited ownership/visibility fields are rejected.
6. Existing request/response field names, limits, statuses, error shape, idempotency behavior, and owner-only PATCH/DELETE remain unchanged except for computing the response `visibility` value from active share grants after the proposed migration.

The shared design adds separate team-scoped read routes and an owner-only share-grant operation. It does not expose a private habit through a shared route just because a caller knows its UUID.

## Proposed sharing model

A habit remains owned by the employee who created it. The owner creates it through the existing private `POST /v1/habits`, then explicitly grants access to one team. There is no separate team-owned habit entity in this proposal. A share is a grant over selected fields, not transfer of ownership.

### Entities and lifecycle

- **Habit:** Existing `habitId`, immutable `ownerEmployeeId`, `title`, `activityType`, `cadence`, and timestamps remain the source of truth. Owner edits continue through existing `PATCH /v1/habits/{habitId}`.
- **HabitShare:** One row per grant lifecycle, associating a habit with one team and a non-empty allow-list of fields. Habit owner is derived through the habit row rather than copied as a second authority. A share can be revoked; re-sharing creates a new grant row. The same habit may have active grants for multiple teams, each with its own field allow-list.
- **Effective visibility:** Derived, not independently mutable: `TEAM_SHARED` when the habit has at least one active share; otherwise `PRIVATE`. This avoids divergence between a visibility flag and its grants. Preserve the existing response's `visibility` field by computing it from active grants.
- **Shared fields and consent:** Initial proposed allow-list is exactly `TITLE`, `ACTIVITY_TYPE`, and `CADENCE`; notes/free text, completions, streaks, badge evidence, and hidden fields are never shared. The habit owner provides explicit per-habit/per-team consent through PUT; no separate recipient opt-in is added because it is not required by the assignment. Product/privacy must approve whether these fields are safe before implementation.
- **Permission:** Only the owner may grant, change, or revoke a share. Grant/update requires Identity Service to confirm the owner is active and currently belongs to the target team. Shared reads require Identity to confirm the viewer is active and a current team member, and each owner represented in the result is active. A shared recipient has read-only access. Owner edits never broaden the field allow-list.
- **Membership loss:** Identity Service, provisioned from the approved corporate HR/team directory, is authoritative. A signed `team_ids` claim is validated but is only a requested-scope hint, never sufficient proof. Habit checks current viewer membership and current owner membership generation on every shared API read; a viewer removed from the team is denied immediately despite a still-valid JWT. When the habit owner leaves the associated team, Identity increments that owner's membership version; the old grant immediately stops matching and Identity emits `TeamMembershipChanged(REMOVED)`, which Habit consumes to revoke that grant. Rejoining does not reactivate it; the owner must explicitly grant again. Identity outage fails closed with `503`.
- **Manager scope:** A Manager can use owner-scoped private self-service for their own habits and, when a current team member, has the same read-only allow-listed shared-habit access as an Employee after Identity's current-membership check. Manager role alone never grants cross-user/private team access or share-grant authority. Manager-created team-owned goals and delegated sharing are out of scope; no separate team-owned-goal entity/API is proposed. Any such feature requires a separate business decision and must not reuse employee-owned HabitShare semantics.
- **Employee deactivation:** Identity's live authorization denies the deactivated principal and suppresses owner shares while inactive. The documented `EmployeeDeactivated.v1` lacks account lifecycle generation, so Habit rejects event cleanup rather than risk a delayed old event revoking a post-reactivation grant. Until Identity adds a monotonic `lifecycleGeneration` incremented on deactivation and reactivation, Habit cannot guarantee that an old grant remains revoked after reactivation if team membership versions do not change. Production sharing must remain disabled until this contract and cleanup handler are deployed. Habits remain attributed; no transfer is implied. Admin receives no content access.
- **Deletion and retention:** Existing owner-only `DELETE /v1/habits/{habitId}` deletes the Habit, all active and previously revoked share rows, and idempotency snapshots in one transaction, and writes a content-free `HabitDeleted` tombstone to the outbox without a foreign key to the deleted row. On explicit share revocation, retain the revoked operational share row for no more than 90 days from `revoked_at`, then delete it. The existing outbox row is the only retained audit/tombstone record: keep its metadata-only payload (event ID/type, aggregate ID/version, share/team IDs where applicable, change, field names, and timestamps) for no more than 90 days from the relevant revocation timestamp or, for a deleted habit, the `HabitDeleted.deletedAt` timestamp; then purge it. The deletion retention clock starts at `deletedAt`, not event publication or delivery. The publisher retry window governs delivery retries only and does not reset or shorten audit retention. No separate audit/archive table or habit field values are retained. Privacy/Legal must approve or replace this period before production.

## Proposed database model and constraints

The current V1 schema has a `visibility='PRIVATE'` check. A future V2 migration proposal is:

1. Create `habit_shares(share_id UUID PRIMARY KEY, habit_id UUID NOT NULL REFERENCES habits(habit_id) ON DELETE CASCADE, team_id UUID NOT NULL, owner_membership_version BIGINT NOT NULL, granted_at TIMESTAMPTZ NOT NULL, updated_at TIMESTAMPTZ NOT NULL, revoked_at TIMESTAMPTZ NULL, revoked_by_employee_id UUID NULL)`. Do not copy owner or team membership into this table; derive owner through the Habit row and team membership through Identity. The stored owner membership version binds consent to the owner's current team-membership generation.
2. Normalize selected fields in `habit_share_fields(share_id UUID NOT NULL REFERENCES habit_shares(share_id) ON DELETE CASCADE, field_name VARCHAR(32) NOT NULL CHECK (field_name IN ('TITLE','ACTIVITY_TYPE','CADENCE')), PRIMARY KEY (share_id, field_name))`. The check enforces the allow-list and composite primary key prevents duplicate fields. API validation requires at least one field; a deferred constraint trigger or equivalent database check must reject a committed active grant with no field rows.
3. Enforce one active grant per `(habit_id, team_id)` with a partial unique index where `revoked_at IS NULL`; add a partial active team-read index on `(team_id, updated_at DESC, habit_id)` and an index `(habit_id, revoked_at)` for lifecycle operations. Re-grant creates a new `share_id`; it never reactivates a revoked row. Delete an explicitly revoked operational row by day 90; keep its metadata-only outbox record as the audit source until its 90-day expiry. Deleting the Habit removes all share rows immediately, while its outbox tombstone remains until 90 days from deletion.
4. V2 migration runs as one coordinated transaction: create `habit_shares`, `habit_share_fields`, and the outbox; remove the V1 `habits_private_visibility` check and persisted `visibility` column; then commit. Existing V1 rows receive no share rows, so remain `PRIVATE`. The API derives `TEAM_SHARED` only from an active grant and uses no other visibility authority. For compatibility, use a maintenance deployment: prepare and back up, drain/stop every V1 instance, apply V2, start only the V2-compatible application, verify private-row visibility and API health, then restore traffic. Do not run V1 and V2 instances together across the column drop or roll back the V1 binary against the V2 schema; recover by forward-fixing or restoring a compatible database backup. If any migration step fails, roll back its transaction. Preserve habit IDs, owner IDs, content, timestamps, and idempotency records; enable shared routes only after verification.
5. Add `aggregate_version BIGINT NOT NULL DEFAULT 0` to `habits`, initialize it to `1` on creation, and increment it under the Habit row lock for every emitted Habit lifecycle event, including the terminal deletion event before deleting the row. Add `outbox_events` with stable `event_id`, aggregate/type/version, correlation ID, occurrence time, JSON metadata payload, `published_at`, `attempt_count`, `next_attempt_at`, `terminal_failure_at`, and safe `last_error`; enforce uniqueness on `(aggregate_type, aggregate_id, aggregate_version, event_type)`. Domain changes and outbox records commit atomically. Retry up to five times with exponential backoff capped at 300 seconds; retain terminal failures for investigation/requeue. Purge published or terminal metadata only after 90 days from event occurrence; never age-purge pending unpublished events. Deletion tombstones have no FK to the deleted Habit. No Habit fields are stored in event payloads. EventBridge delivery remains unwired.

`team_id` is an opaque Identity-owned UUID, not a foreign key into another service's database. The database constraints validate share structure/field allow-list; Habit Service validates current membership/ownership in application authorization. Do not copy Identity's team-membership table into Habit Service as an unreviewed new source of truth.

## Proposed REST API contract

All paths use JSON and the existing signed JWT/resource-server rules. `employeeId`, owner IDs, visibility, role, and team membership are derived/validated server-side; never accept them as authority in JSON. Shared responses use `Cache-Control: private, no-store` and `application/problem+json` errors.

### Owner share management

#### `PUT /v1/habits/{habitId}/shares/{teamId}`

Create or replace the owner-controlled grant for a team. Requires `ROLE_EMPLOYEE`, `habit.ownerEmployeeId == token.employee_id`, a validated token whose `team_ids` contains the requested team, and a live Identity authorization response confirming the owner is active and currently belongs to that team. The claim scopes the requested team; it is not sufficient proof by itself. If new, return `201 Created`; changing the active field list returns `200 OK`; repeating an identical PUT is idempotent and returns `200 OK`. Revoked grants are never reactivated: a re-grant inserts a new `share_id` row. In one database transaction, update/insert the active grant and write `HabitSharingChanged.v1` to the Habit-owned outbox. The outbox event is published only after commit.

Request:

```json
{
  "sharedFields": ["TITLE", "ACTIVITY_TYPE"]
}
```

Rules: `sharedFields` is required, non-empty, contains unique allowed enum strings only, and is limited to the proposed allow-list. Request-supplied `ownerEmployeeId`, `visibility`, `teamId`, or `shareId` are rejected as unknown/prohibited fields. Share management never accepts values for habit content; values always come from the owner's Habit record. Identity's live authorization check must confirm the owner is active/currently a member of the team before the transaction commits.

Response:

```json
{
  "shareId": "123e4567-e89b-42d3-a456-426614174010",
  "habitId": "123e4567-e89b-42d3-a456-426614174000",
  "teamId": "123e4567-e89b-42d3-a456-426614174020",
  "sharedFields": ["TITLE", "ACTIVITY_TYPE"],
  "grantedAt": "2026-11-18T12:00:00Z",
  "updatedAt": "2026-11-18T12:00:00Z"
}
```

#### `DELETE /v1/habits/{habitId}/shares/{teamId}`

Owner-only revocation. In one transaction set `revoked_at` and append metadata-only `HabitSharingChanged(REVOKED)` outbox record. The authorization boundary is the active-share check: a request whose check passed before the revocation commit may finish in flight, and already-delivered data cannot be recalled; a check performed after commit must deny. Requests started after commit therefore return the generic `404`, even while a member JWT remains valid. Do not serve the decision from a stale cache or replica. Return `204 No Content`. Repeated revoke or a grant that does not belong to this owner returns a non-disclosing `404`; do not reveal another owner's grant. Re-grant after revocation creates a new `share_id`/row and grant timestamp; it does not reactivate the old grant. The owner may revoke after losing team membership because revocation only reduces access.

### Team-member reads

#### `GET /v1/teams/{teamId}/shared-habits`

Requires either `ROLE_EMPLOYEE` or `ROLE_MANAGER`, a validated signed token whose `team_ids` contains `{teamId}`, and a live Identity authorization response confirming the viewer is an active/current member and each returned habit owner is active. A stale claim alone never authorizes access. Optional query parameters: `limit` (integer, default 50, range 1–100) and opaque `cursor` for the next page; no search/filter parameters in this contract. Returns `200 OK` with `{ "items": [shared habit representations], "nextCursor": "opaque-or-null" }`, ordered by `updatedAt` descending then `habitId` ascending. Empty result is `{ "items": [], "nextCursor": null }`. Missing team claim or Identity authorization denial returns generic `404`; Identity unavailable/timeout returns generic `503` and no habit data.

#### `GET /v1/teams/{teamId}/shared-habits/{habitId}`

Uses the same role and live team-membership/owner-active checks. It returns `200 OK` only for an active share of this habit to exactly this team. A private habit, revoked share, wrong team, unknown team, or absent habit returns the same `404` response. Identity unavailable/timeout returns generic `503`. Do not fall back to the private owner endpoint or return private fields.

Shared response includes only the selected fields, plus the share context; `ownerEmployeeId` is deliberately omitted unless product/privacy owners approve attribution:

```json
{
  "habitId": "123e4567-e89b-42d3-a456-426614174000",
  "teamId": "123e4567-e89b-42d3-a456-426614174020",
  "visibility": "TEAM_SHARED",
  "sharedFields": ["TITLE", "ACTIVITY_TYPE"],
  "title": "Morning walk",
  "activityType": "WALKING",
  "sharedAt": "2026-11-18T12:00:00Z",
  "updatedAt": "2026-11-18T12:00:00Z"
}
```

`cadence` must be omitted unless `CADENCE` is in the grant. Omitted values are absent JSON properties, not nulls. Shared views do not contain owner ID, private notes, private completions, or any fields not selected by the owner.

A non-member and a member requesting an absent/revoked share receive the same generic error structure (the `instance` path reflects the request):

```json
{
  "type": "about:blank",
  "title": "Not Found",
  "status": 404,
  "detail": "Shared habit not found.",
  "instance": "/v1/teams/123e4567-e89b-42d3-a456-426614174020/shared-habits/123e4567-e89b-42d3-a456-426614174000"
}
```

### Error and disclosure semantics

- `401`: missing or invalid signed JWT.
- `403`: valid principal has neither Employee nor Manager capability for team-read routes; employee-only share management requires Employee capability. Manager/Admin roles do not bypass owner checks.
- `404`: inaccessible/private/non-owned habit for private IDs; absent/revoked share; non-member/unknown team for team-scoped reads. A non-member and a member requesting an absent shared resource receive the same Problem Details shape and generic detail; path-specific `instance` is naturally different.
- `503`: Identity's membership authorization service is unavailable or times out. Fail closed and return no shared content; do not convert the failure to an allow decision.
- `400`: malformed JSON, unknown/prohibited fields, invalid team/habit UUID, empty/duplicate/unsupported `sharedFields`.
- `409`: only if concurrent share mutation creates a state/version conflict that cannot be represented as idempotent PUT.
- `422`: other well-formed domain validation errors, consistent with the existing private-habit convention.

## Authorization and privacy rules

1. Private owner routes remain `/v1/habits` and `/v1/habits/{habitId}` and require Employee or Manager capability plus owner match. These routes never return another employee's habit, even if it is shared; shared reads use the team-scoped routes only. Share grant/revoke remains Employee-only.
2. Every shared read requires an allowed role, the requested team in the validated JWT `team_ids` claim, a live Identity authorization decision for the viewer and active owner, and an active HabitShare grant for that exact team/habit. The Identity check is performed for every request and fails closed on timeout/unavailability (return a generic `503`; return `404` for an authorization denial). A Manager role alone is insufficient. Admin alone is insufficient; an Admin who also has an Employee/Manager role must still pass every check.
3. Owner actions use an owner-scoped query and return `404` for another owner's ID. Share grant requires owner match plus current membership. Revoke requires owner match but not current membership.
4. Managers can read the same allow-listed shared fields as other members only when their authenticated principal is a current member of the requested team. On private routes they can access only their own records; Manager role alone is not membership and never exposes another employee's habits. Managers cannot edit/revoke another employee's share or create a share on another employee's behalf.
5. Admin role alone grants no shared or private wellness access. A multi-role principal may use only the explicit Employee/Manager capability and current team membership; Admin does not widen it.
6. Sharing is explicit, team-specific, field-specific, revocable, and read-only for recipients. Habit updates by the owner can change an already shared selected value but never expand the share. Revocation makes future shared-route reads fail immediately based on Habit Service state, independent of the member's still-valid JWT.
7. Cache-control stays `private, no-store`; do not log shared values or expose habit data through event payloads unless it is in the documented, explicitly consented field allow-list and delivered only to authorized consumers.

### Employee / Manager interactions

- Employees create their own private goal through the existing endpoint and may then explicitly grant selected fields to a team they currently belong to. They continue to have full self access on private endpoints.
- Employees who belong to the team can view only each owner's selected fields on the team's shared-habit routes. They cannot modify the shared source record.
- Managers who are team members can view those same shared fields and use private self-service routes for their own records. They receive no private route privilege over their team and cannot create/change/revoke shares. Team-owned goals and delegated sharing are out of scope for this milestone and require a separate business decision.

## Identity authorization contract and provisioning status

Identity Service now owns employee status, lifecycle generation, team membership, and the live authorization API. Production directory/IdP provisioning remains an external integration; the team claim is only a scope hint and the live database decision remains authoritative. The proposed five-minute token maximum is defense in depth, not the membership revocation mechanism.

### Internal Identity authorization contract (implemented; production provisioning pending)

`POST /internal/v1/team-membership/authorize` accepts `{ "teamId": "<uuid>", "viewerEmployeeId": "<uuid>", "ownerEmployeeIds": ["<uuid>", "..."] }` (up to 100 unique owner IDs) and requires workload authentication. A successful response includes `viewerAuthorized`, `viewerMembershipVersion`, and versions only for active in-team owners. Denied/inactive/non-member viewers receive `200` with `viewerAuthorized=false` and an empty owner map; unknown/inactive/non-member owners are omitted and never authorized. Duplicate IDs are deduplicated. Malformed requests receive `400`; missing/invalid workload credentials receive `401`/`403`; missing production workload configuration fails closed. Identity increments membership version on each add/remove transition. Habit stores the owner's team membership version per share and compares it on every shared read. This API is private service-to-service only.

Employee records also have `lifecycleGeneration`, incremented on deactivation and reactivation. `EmployeeDeactivated.v1` carries that generation as `aggregateVersion` and in `lifecycleGeneration`; the legacy `membershipVersion` field is emitted as a compatibility alias. The current authorization response contains only membership versions. Before Habit can safely store/compare the lifecycle generation on each grant, Identity and Habit need a coordinated additive response field (`ownerLifecycleGenerations`, and optionally `viewerLifecycleGeneration`). Until both sides deploy that contract and Habit's event consumer, lifecycle-event revocation after reactivation is not safe to enable. Live Identity authorization still denies inactive employees.

For `GET /v1/teams/{teamId}/shared-habits`, Habit processes at most 100 candidate active shares per page and at most 5 pages (500 candidate shares / 5 Identity authorization batches) in one HTTP request. Each batch contains the viewer and unique owners for that page; return only shares whose owner membership version matches the grant's stored version. Pagination snapshots the maximum database-generated immutable `share_sequence` and continues by ascending sequence; concurrent Habit edits cannot reorder candidates, and grants created after the snapshot are deferred to a later traversal. If the work budget is reached, return collected items and a cursor positioned after the last candidate examined; the next request continues. For single-habit GET or share grant, send a one-owner batch. Identity unavailability or timeout returns generic `503` and no habit data; denial returns generic `404`. The JWT team claim remains only a scope hint.

Identity commits team membership changes before acknowledging them. `TeamMembershipChanged.v1` includes per-team membership version and correlation/envelope IDs; `REMOVED` is a cleanup hint only. Duplicate/out-of-order versions are monotonic. `EmployeeDeactivated.v1` includes lifecycle generation, but Habit cleanup must compare it with the generation bound to each grant; until that consumer integration exists, do not claim deactivation-event cleanup is complete. Neither event authorizes a read. Live Identity remains authoritative; in-flight requests whose check preceded a removal/revocation commit may finish, while checks after commit deny.

## Future lifecycle events (design only)

**Implementation status:** Habit lifecycle changes persist atomically to the transactional outbox with stable event IDs and aggregate versions. The publisher-neutral transport boundary records up to five attempts with exponential backoff (1-second base, capped at 300 seconds), then marks the row terminal with a safe error class and timestamp. Operators inspect the retained row (`event_id`, type, aggregate/version, attempt count, last error, terminal timestamp), remediate, and explicitly requeue; requeue preserves event ID, payload, correlation ID, and aggregate version. The 90-day audit clock starts at event occurrence (revocation or `deletedAt`); only published or terminal rows may be purged after 90 days. Pending unpublished events are never deleted merely for age. No EventBridge transport, rule, subscription, scheduler, or deployment is configured, so no delivery is claimed.

Request handlers accept a UUID `X-Correlation-Id` or generate one at the HTTP boundary, return it in the response header, and persist that exact value in the outbox. Identity membership cleanup propagates its source event's correlation ID. Current deactivation cleanup is blocked pending the lifecycle-generation contract above.

Collection pagination uses a database-generated immutable `share_sequence` high-water snapshot and ascending sequence keyset, with 100 candidates per page and at most five pages/batches per request. Habit edits cannot move an existing grant across the cursor; later grants appear in a later traversal. Each request performs fresh Identity authorization without caching decisions.

**Identity contract blocker:** `EmployeeDeactivated.v1` currently has no lifecycle generation. Habit rejects this event for cleanup until Identity adds a monotonic `lifecycleGeneration` advanced on deactivation and reactivation. Until then, live Identity authorization remains authoritative and denies inactive owners; do not infer status from event delivery order. Membership removal cleanup remains supported using team-specific `TeamMembershipChanged.v1.membershipVersion`.

## Event catalog

Common event envelope fields such as event ID, correlation ID, occurrence time, and version are defined in the [event catalog](event-catalog.md).

Example `detail` for a grant (metadata-only; no shared values):

```json
{
  "eventId": "123e4567-e89b-42d3-a456-426614174030",
  "eventVersion": 1,
  "correlationId": "123e4567-e89b-42d3-a456-426614174031",
  "occurredAt": "2026-11-18T12:00:00Z",
  "aggregateId": "123e4567-e89b-42d3-a456-426614174000",
  "aggregateVersion": 2,
  "shareId": "123e4567-e89b-42d3-a456-426614174010",
  "habitId": "123e4567-e89b-42d3-a456-426614174000",
  "teamId": "123e4567-e89b-42d3-a456-426614174020",
  "change": "SHARED",
  "sharedFields": ["TITLE", "ACTIVITY_TYPE"]
}
```

## Security test scenarios

These are acceptance scenarios for the implemented Habit Service slice; Identity deactivation cleanup and EventBridge delivery remain blocked on the dependencies described below.

| Scenario                                                                        | Expected result                                                                                                                                                |
| ------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Non-member requests a team's shared-habit list with a valid signed Employee JWT | Identity live check denies; Habit returns generic `404`, no shared content.                                                                                    |
| Current member requests a habit with no active grant to that team               | Same generic `404` as an absent share; no private fields or existence disclosure.                                                                              |
| Owner revokes a grant while recipient's JWT remains valid                       | Next API request returns `404` because active grant is checked on every read.                                                                                  |
| Identity removes an employee while their JWT still includes that team           | Identity check denies immediately; stale claim cannot preserve access; generic `404`.                                                                          |
| Habit owner leaves the associated team while team recipients retain valid JWTs  | Identity returns a new owner membership version; live check suppresses the share immediately and the membership event revokes it.                              |
| Habit owner later rejoins the same team                                         | Old grant version does not match; the owner must explicitly grant again with a new `shareId`.                                                                  |
| Identity membership authorization endpoint times out/unavailable                | Fail closed with generic `503`; no shared data and no cached allow decision.                                                                                   |
| Manager has a current team membership and a share is active                     | May read only selected fields on team route and own private records; cannot mutate another owner's habit/share.                                                |
| Manager role exists but manager is not a current member of requested team       | Generic `404` for team reads; role alone grants no cross-user shared/private wellness access.                                                                  |
| Manager tries to grant, change, revoke, or re-share another employee's habit    | Non-disclosing `404`; no database/outbox mutation.                                                                                                             |
| Admin-only token attempts private or shared-habit read                          | Denied with no habit values. An Admin+Employee/Manager token still needs self ownership or live team membership and active grant.                              |
| Habit is deleted while multiple shares are active                               | One transaction deletes Habit and operational shares/idempotency data and writes a content-free terminal tombstone; subsequent reads are `404`.                |
| Owner account is deactivated while grants are active                            | Live Identity owner-active check suppresses shared data immediately; event cleanup is blocked until Identity adds lifecycle generation; no automatic transfer. |
| Duplicate share/revoke event is replayed                                        | Consumer deduplicates by `eventId`; no duplicate state changes or re-grants.                                                                                   |
| Older share grant/update arrives after a newer revoke or delete                 | Consumer compares Habit aggregate version, ignores stale event, and never resurrects a terminal deletion.                                                      |
| Owner re-grants a previously revoked team share                                 | New `shareId` and higher Habit aggregate version; old row remains revoked; access resumes only after commit and current Identity authorization.                |
| Event consumer asks for shared field values                                     | No event includes field values; access is unavailable until a separate reviewed design authorizes a consumer.                                                  |

## Decisions resolved for this proposal and approvals still required

**Proposed design decisions:** owner-controlled, per-team grants; shared recipients are read-only; Manager reads are allowed only as current team members; no manager-owned goal/delegated sharing API in this milestone; only TITLE/ACTIVITY_TYPE/CADENCE are candidates for the initial field allow-list; live Identity authorization is required on every team read/grant; a five-minute team-claim token lifetime is defense in depth, not the revocation guarantee; owner deactivation suppresses shared visibility via live Identity authorization; membership-removal events asynchronously clean stale team grants; employee-deactivation event cleanup awaits an Identity lifecycle-generation field; re-grant creates a new row; V2 derives response visibility only from active grants; lifecycle events contain metadata and no shared values; V2 uses a transactional outbox.

**Requires explicit business/privacy/security approval before implementation or production:**

1. Approve the exact shareable field allow-list and per-habit/per-team consent language; the proposed three fields can reveal wellness intent.
2. Approve the 5-minute maximum team-claim lifetime and the synchronous Identity authorization dependency, including workload authentication, availability target, timeout, fail-closed behavior, and the defined pre-commit in-flight request boundary.
3. Confirm employee deactivation revokes shares without ownership transfer and requires re-sharing after reactivation; approve how any exceptional transfer is handled.
4. Approve 90-day non-content revoked-grant/tombstone retention in the existing outbox, measured for deletion records from `HabitDeleted.deletedAt`, or specify the required alternate privacy/legal retention period.
5. Confirm no team-owned goal or manager delegation is needed in this milestone, and whether owner attribution should remain hidden in shared responses.
6. Confirm no consumer receives shared field values through EventBridge in this milestone; any later exception requires a new privacy/security-reviewed ADR and targeted event rule. Approve the maintenance-window V2 deployment and recovery approach before scheduling the destructive visibility-column drop.

Until these approvals and production Identity provisioning are satisfied, do not production-enable shared-habit routes. EventBridge publisher/subscription wiring and the Identity deactivation-generation contract are additional integration prerequisites; local outbox persistence alone does not deliver events.

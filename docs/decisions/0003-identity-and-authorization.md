# ADR 0003: Identity Service credentials with service-side JWT authorization

- **Status:** Current implementation; production security review remains
- **Date:** 2026-11-15
- **Decision owners:** TeamPulse project stakeholders

## Context

The assignment requires an Identity Service and role-based access. Wellness information must remain private by default, and manager insight must not expose individual private records. Identity Service supports database-backed username/password authentication and issues access JWTs. Employee provisioning and credential lifecycle remain Identity Service responsibilities.

## Proposed decision

- Authenticate employees through Identity Service `POST /v1/auth/login` with normalized usernames and BCrypt-verified passwords. The browser keeps the returned short-lived access token in memory only; it does not persist credentials or tokens. Development and production use the same flow and separate signing secrets.
- Use Java 21, Spring Boot 3.x, and Spring Security's JWT resource-server support. For the current six-service implementation, Identity issues HS256 bearer JWTs and every service explicitly validates HS256, issuer, audience, expiry, not-before, and required claims using the shared `TEAM_PULSE_JWT_SECRET`; local/test uses a distinct `TEAM_PULSE_LOCAL_JWT_SECRET`. HS256 verification gives every verifier the ability to mint tokens, so production secret distribution, access control, and rotation require explicit security review.
- Identity Service owns employee credentials, active status, role assignment, and team membership/provisioning integration. It exposes self identity and tightly scoped admin lifecycle APIs.
- Use opaque `employee_id` and `team_ids` claims, plus `roles` (`EMPLOYEE`, `MANAGER`, `ADMIN`), with standard issuer/subject/audience/time claims. Do not use email as the authorization key or place wellness data in tokens.
- Each service performs resource-level authorization from the validated principal and its own owned data. A role alone never grants access to another employee's private wellness records. Manager team insight is aggregate-only; Admin does not receive private wellness access.
- Use short-lived access tokens. Team/role deactivation prevents new tokens; behavior of already-issued tokens is bounded by expiry unless a revocation mechanism is explicitly selected.

## Rationale

Identity Service owns credential verification and token issuance. Each downstream service owns authorization for its resources, preserving explicit service data ownership and keeping wellness privacy rules backend-enforced.

## Consequences

- Credential provisioning/reset controls, rate limiting, production secret custody, and employee lifecycle integration require security review. Services must fail closed on invalid claims or unavailable trusted key material.
- A stale team/role claim may remain usable until token expiry. Select an expiry/deactivation SLA and test its security impact; use revocation/introspection only if the threat and provider justify it.
- EventBridge/Lambda handlers use distinct least-privilege AWS execution roles for their owning service's event targets and data; they do not reuse employee JWTs or static shared credentials. Any future machine API call needs its own reviewed service-authentication contract.
- Development and production use the same login contract with separate signing secrets; development signing material must be impossible to enable in deployed profiles.

## Unresolved

Confirm credential policy and abuse controls, issuer/audience configuration, token lifetime and revocation behavior, shared HS256 secret custody/rotation, employee provisioning source, and approval process for Manager/Admin assignment.

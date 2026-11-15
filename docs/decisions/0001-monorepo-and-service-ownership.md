# ADR 0001: Monorepo with explicit service ownership

- **Status:** Proposed
- **Date:** 2026-11-15
- **Decision owners:** TeamPulse project stakeholders

## Context

TeamPulse is a new engineering case study expected to cover six backend capabilities, a SvelteKit frontend, AWS infrastructure, and shared tests and documentation. The project explicitly proposes a monorepo. The repository currently contains only its initial README and Git configuration; there are no services or runtime constraints to preserve.

## Decision

Use one Git repository for the frontend, all six backend services, AWS deployment documentation, tests, and project documentation. Keep clear directory boundaries and require each backend service to own its API and data. Do not permit direct cross-service database writes.

Retain the six required, independently owned microservice boundaries: Identity, Habit, Challenge, Event Tracking, Insight, and Notification. Each is a target deployable service unit with its own API and data ownership. Implementation may be sequenced incrementally, beginning with a narrow vertical slice; sequencing does not permit merging, renaming, or removing services. Physical RDS topology and per-service task counts/autoscaling remain operational choices, not reasons to share database writes or collapse service ownership.

Milestone 1.1 clarifies that all six names in the assignment remain independently owned target service units; incremental delivery changes sequencing only, not service count or ownership. See [the service boundary and data contracts](../architecture/service-boundaries-and-data.md).

## Rationale

- This follows the requested monorepo and makes a case-study change, its tests, and its documentation reviewable together.
- A single repository reduces initial coordination and CI setup for a small project while preserving service ownership boundaries.
- Incremental implementation avoids empty boilerplate and defers the operational cost of microservices until a vertical slice demonstrates the need.
- Data ownership protects service boundaries without prematurely prescribing one physical database per service.

## Consequences

- CI should detect affected projects and run relevant checks as the repository grows; it need not be introduced before there is buildable code.
- Shared code should remain limited and intentional; shared libraries must not couple service internals or bypass API/event contracts.
- Repository-wide changes need compatible ownership and review conventions as contributors increase.
- Service count, runtime deployment shape, database placement, and event contracts require later decisions. This ADR does not decide them.

## Revisit when

Revisit if independent release cadence, access control, compliance boundaries, repository scale, or team ownership creates measurable friction that outweighs the benefits of the monorepo.

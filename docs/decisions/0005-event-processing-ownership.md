# ADR 0005: EventBridge delivery with service-owned Lambda consumers

- **Status:** Proposed for Milestone 1.1 review
- **Date:** 2026-11-15
- **Decision owners:** TeamPulse project stakeholders

## Context

The assignment requires AWS EventBridge and Lambda alongside six independently owned microservices. Activity completion must lead to streak, challenge progress/badge, insight, and notification updates. Direct cross-service database writes would violate service ownership, while routine synchronous calls between all six services would create unnecessary coupling.

## Proposed decision

- Use versioned EventBridge events for asynchronous domain interactions and use producer-owned transactional outbox records so committed domain changes are not silently lost before publish.
- EventBridge invokes Lambda handlers owned by the consuming microservice. A handler can implement that service's event-driven domain work and may write only that service's data, using a distinct least-privilege Lambda execution role.
- Event Tracking owns its completion/streak handlers and DynamoDB data; Challenge owns progress/badge handlers and PostgreSQL data; Insight owns projection handlers and DynamoDB data; Notification owns delivery handlers and its PostgreSQL data.
- Use at-least-once delivery with application event-ID deduplication, bounded retries, a dead-letter destination, monitoring, and controlled replay. Do not promise exactly-once processing or cross-service transactions.
- Do not use a generic Lambda to write multiple services' databases. Do not introduce synchronous service-to-service API calls for the normal event flow unless a separately reviewed requirement needs them.

## Rationale

This uses the AWS components required by the assignment, preserves each microservice's ownership of domain rules and storage, and allows implementation to proceed service by service. Eventual consistency is explicit and observable rather than hidden behind direct database coupling.

## Consequences

- Event schemas, outbox persistence, deduplication, target retry/DLQ configuration, replay authorization, and event retention are required design/test concerns.
- Lambda handlers are part of a service's deployable boundary and release ownership; their IAM permissions and any VPC/database connectivity must be scoped to that service only.
- Activity completion does not make challenge progress instantly consistent. The frontend must represent pending processing and query the owning service for current state.
- EventBridge may deliver duplicates and events may arrive out of order. Consumers use stable producer event IDs and aggregate versions to avoid duplicate/stale state updates.

## Unresolved

Choose retry count/window, dead-letter retention/replay authority, outbox publisher lifecycle, event retention/rebuild capabilities, and per-environment Lambda/ECS scaling after operational requirements are approved. This ADR does not create AWS resources or infrastructure-as-code.

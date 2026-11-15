# ADR 0004: Static SvelteKit frontend on private S3 behind CloudFront

- **Status:** Proposed for Milestone 1.1 review
- **Date:** 2026-11-15
- **Decision owners:** TeamPulse project stakeholders

## Context

The assignment requires SvelteKit, Svelte 5, TypeScript, employee/manager dashboards, and Amazon S3 frontend hosting. S3 does not execute SvelteKit server routes or provide HTTPS from its website endpoint. Authenticated wellness pages must not be baked into public static output or shared caches.

## Proposed decision

- Build SvelteKit as a static client-rendered application shell, using the static adapter and Svelte 5 runes. Load authenticated/personalized data from backend APIs after sign-in; do not prerender private dashboard data.
- Host immutable static assets in a private S3 bucket and deliver them over HTTPS through CloudFront with Origin Access Control. Configure SPA route fallback for direct route loads.
- Use a separate HTTPS API hostname routed through the Application Load Balancer. Do not cache API responses at CloudFront.
- Submit username/password credentials to Identity Service over HTTPS. Keep short-lived access tokens in memory only, send them only to the configured API origin, and do not persist credentials or tokens in browser storage or URLs.
- Treat frontend route guards and role-aware navigation as presentation only. Backend APIs enforce all access decisions.

## Rationale

This retains the required S3 hosting, uses CloudFront to provide TLS and private-origin access, and avoids adding an always-running SvelteKit server solely to render dashboards whose data is already API-protected.

## Consequences

- Server-side SvelteKit load functions/endpoints are unavailable in the static deployment. Any future requirement for server rendering or server-only secrets requires a new hosting decision, not a hidden runtime assumption.
- Browser token handling increases exposure to cross-site scripting. Use a strict Content Security Policy, minimize client dependencies, and avoid unsafe inline script. Clear the session on logout and API `401`; after reload, require sign-in again.
- Authenticated API responses, including team aggregates, use `Cache-Control: private, no-store`; static asset caching is limited to content-hashed files.
- CloudFront, a domain, and certificates must be planned with the manual AWS Management Console deployment. CloudFront is an additional service needed for the HTTPS/private-S3 delivery pattern; no Terraform or infrastructure code is implied.

## Unresolved

Confirm static output and route fallback behavior, approved domain and certificate ownership, credential policy and token expiry/revocation behavior, API CORS origin, CSP policy, and whether future product requirements need SSR. No AWS resources are implemented by this ADR.

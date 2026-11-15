# TeamPulse Web

A static SvelteKit/Svelte 5/TypeScript application for Employee, Manager, and Admin workflows. It uses `PUBLIC_*` build-time API origins and does not store private API responses in browser storage.

## Technology

- SvelteKit with `@sveltejs/adapter-static`
- Svelte 5 runes
- TypeScript
- Vite
- Vitest and Testing Library
- `teampulse-ui` Stencil Web Components

Private API responses use `cache: no-store`. Route guards are usability controls; backend authorization remains authoritative.

## Setup

Prerequisites: Node.js/npm and the required backend services/ports.

```sh
cd frontend/teampulse-web
cp .env.example .env
npm install
npm run dev
```

The `.env.example` file names the Identity, Habit, Challenge, Event Tracking, Insight, and Notification origins. Copy it to `.env`, replace local placeholders if needed, and rebuild/restart after changing static build-time values. Never put JWT secrets or credentials in `PUBLIC_*` variables.

Static build:

```sh
npm run build
```

The generated static files are placed in the configured build output directory.

## Routes

- `/` — redirects to login.
- `/login` — username/password sign-in against Identity.
- `/dashboard` — personal habits, challenges, insights, badges, and activity entry.
- `/habits` — owner-private habit CRUD and explicit team sharing.
- `/challenges` — challenge discovery, participation, own progress/badges, and Manager team progress.
- `/analytics` — own activity insights with UTC range and activity filters.
- `/manager` — Manager team aggregate insights with privacy suppression.
- `/notifications` — notification preferences, history, and mark-read actions.
- `/admin/overview` — identity/team overview.
- `/admin` — employee/team/membership administration.
- `/admin/challenges` — challenge creation, review, edit, and archive.

Navigation and route content are role-gated. Employee/admin/manager-only access is still enforced by backend APIs.

## Authentication lifecycle

The login page sends `POST /v1/auth/login` to the configured Identity origin. It then loads `GET /v1/me` and `GET /v1/me/teams`, derives the current employee and roles, and establishes the browser session.

The access token is kept in memory and `sessionStorage`; reload restores an existing token/session, but an invalid/expired token is cleared after an authenticated API `401`. No refresh-token, OAuth2/OIDC, or production IdP flow is implemented. Logout clears the session.

JWT values originate only from Identity. The frontend must not accept employee/owner identifiers as a substitute for backend ownership authorization.

## API integration

Public environment names are:

- `PUBLIC_IDENTITY_API_URL`
- `PUBLIC_HABIT_API_URL`
- `PUBLIC_CHALLENGE_API_URL`
- `PUBLIC_EVENT_API_URL`
- `PUBLIC_INSIGHT_API_URL`
- `PUBLIC_NOTIFICATION_API_URL`

These values are embedded during the static build and are not secrets. Review each backend's CORS policy before exposing deployment origins.

The UI uses:

- Identity `/v1/auth/login`, `/v1/me`, `/v1/me/teams`, and `/v1/admin/**`
- Habit owner/share routes
- Challenge discovery, participation, personal progress, badges, leaderboard/team-progress routes
- Event Tracking activity-completion and streak routes
- Insight personal and team aggregate routes
- Notification preferences and history/read routes

A missing backend or origin produces an API/configuration error; the UI does not synthesize wellness data.

## Features and limits

- Habit CRUD, explicit team field sharing, and private owner reads
- Challenge join/leave, opt-in leaderboard consent, personal progress/badges
- Manager team progress is shown only under the backend aggregate policy
- UTC activity ranges and type filters for personal analytics
- Notification preferences, quiet-hours fields, history, and mark-read
- Admin employee/team/membership and challenge administration

The UI never displays individual wellness records to Managers. Team insight data is suppressed below the backend's `k=5` cohort threshold. Local notification delivery is not a production consent or provider implementation.

## Validation

```sh
npm test
npm run check
npm run build
```

For watch mode:

```sh
npm run test:watch
```

Run checks from `frontend/teampulse-web`.

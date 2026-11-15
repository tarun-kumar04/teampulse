# TeamPulse contributor guidance

## Project boundaries

- This repository is a monorepo for the TeamPulse wellness and team engagement case study. Follow the approved architecture and decisions in `docs/`.
- Do not create application services, frontend code, or Terraform before the project roadmap and architecture review authorize that milestone.
- Keep changes focused. Avoid generic frameworks, dependencies, and abstractions without a demonstrated requirement.

## Engineering practices

- Use Java 21 and Spring Boot 3.x conventions for backend work; use SvelteKit, Svelte 5 runes, and TypeScript for frontend work.
- Keep service responsibilities and data ownership explicit. Do not have one service write directly to another service's data store or tables.
- Treat wellness data as private by default. Enforce authorization in backend APIs, not only in the UI. Team sharing must be explicit; do not expose individual wellness records through manager or team views without an approved policy.
- Use least-privilege access, keep credentials and local environment files out of version control, and never commit real secrets.
- Add focused automated tests with behavior changes. Do not claim tests, builds, or deployments passed unless they were run and verified.
- Record consequential architectural choices and unresolved assumptions in `docs/decisions/` and `docs/architecture/`.

## Change workflow

- Inspect the relevant code and existing conventions before editing.
- Prefer small, reviewable, independently verifiable milestones.
- Update documentation when a change alters an API, privacy boundary, operating procedure, or architectural assumption.
- Do not change GitHub settings, push commits, or introduce infrastructure resources unless explicitly requested.

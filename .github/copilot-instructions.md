# Copilot instructions for TeamPulse

- Read `AGENTS.md` and the relevant architecture/decision records before making changes.
- Work only within the approved milestone; the current repository foundation does not authorize generating application services, frontend code, or Terraform.
- Protect wellness information: default to employee-private data, require explicit sharing, and enforce authorization in backend APIs. Do not infer that managers may view individual records.
- Respect service ownership; avoid cross-service database writes and avoid adding dependencies or abstractions without a concrete need.
- Add or update focused tests for behavior changes and report only validations that were actually run.
- Keep secrets out of source control and use least-privilege security practices.

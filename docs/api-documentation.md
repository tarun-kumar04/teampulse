# API Documentation

## OpenAPI / Swagger

All six Spring Boot services include Springdoc OpenAPI UI. Local documentation URLs are available while the corresponding service is running. Documentation endpoints are anonymous so Swagger UI can load its specification; business API security remains unchanged. The generated OpenAPI operations advertise the existing JWT Bearer requirement, except the public Identity login operation and the Identity workload-token endpoint.

| Service        | Local base URL          | Swagger UI                                    | OpenAPI JSON                        | OpenAPI YAML                             |
| -------------- | ----------------------- | --------------------------------------------- | ----------------------------------- | ---------------------------------------- |
| Identity       | `http://localhost:8081` | `http://localhost:8081/swagger-ui/index.html` | `http://localhost:8081/v3/api-docs` | `http://localhost:8081/v3/api-docs.yaml` |
| Habit          | `http://localhost:8082` | `http://localhost:8082/swagger-ui/index.html` | `http://localhost:8082/v3/api-docs` | `http://localhost:8082/v3/api-docs.yaml` |
| Challenge      | `http://localhost:8083` | `http://localhost:8083/swagger-ui/index.html` | `http://localhost:8083/v3/api-docs` | `http://localhost:8083/v3/api-docs.yaml` |
| Event Tracking | `http://localhost:8084` | `http://localhost:8084/swagger-ui/index.html` | `http://localhost:8084/v3/api-docs` | `http://localhost:8084/v3/api-docs.yaml` |
| Insight        | `http://localhost:8085` | `http://localhost:8085/swagger-ui/index.html` | `http://localhost:8085/v3/api-docs` | `http://localhost:8085/v3/api-docs.yaml` |
| Notification   | `http://localhost:8086` | `http://localhost:8086/swagger-ui/index.html` | `http://localhost:8086/v3/api-docs` | `http://localhost:8086/v3/api-docs.yaml` |

The Recommendation Microservice is absent; no Swagger endpoint is defined for it.

## Deployed/public URLs

No public Swagger URL is published here. The workspace does not contain API Gateway route definitions, the deployed Gateway URL, path rewrite rules, or per-service ALB target mappings. Therefore a local service path cannot safely be promoted to a public Gateway URL. Confirm each deployed route and whether API Gateway exposes `/swagger-ui/**` and `/v3/api-docs/**` before sharing a public link. An API Gateway route may omit documentation paths even when the task itself serves them.

The deployment details supplied for this work say API Gateway forwards to the ALB over HTTP on port 80; the gateway-to-service route patterns and API Gateway-to-client host/path are not specified in repository configuration. The ALB is documented with an HTTP port-80 listener only, not HTTPS.

## Authentication notes

- Identity `POST /v1/auth/login` is public and returns the short-lived employee JWT. `GET /v1/me/**` and `/v1/admin/**` remain protected by the service's current role rules.
- Identity `POST /internal/v1/team-membership/authorize` uses the configured workload Bearer token and is not an employee JWT endpoint.
- Habit, Challenge, Event Tracking, Insight, and Notification APIs use their existing JWT resource-server authorization and resource-level checks. Swagger's authorization control helps send a token; it does not mint one or change API permissions.
- Do not use real employee data or production credentials when exploring the documentation. Swagger requests are not a substitute for privacy/authorization tests.

## Implemented API surface summary

| Service        | Main implemented REST paths                                                                                                                                                                     |
| -------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Identity       | `POST /v1/auth/login`; `GET /v1/me`, `/v1/me/teams`; admin employee/team/membership routes under `/v1/admin`; internal membership authorization under `/internal/v1/team-membership/authorize`. |
| Habit          | Private CRUD under `/v1/habits`; explicit share grant/revoke under `/v1/habits/{habitId}/shares/{teamId}`; shared reads under `/v1/teams/{teamId}/shared-habits`.                               |
| Challenge      | Challenge collection/detail/create/update/archive under `/v1/challenges`; participation join/leave; `/v1/me/challenges`, `/v1/me/badges`; team progress and employee-participant leaderboard.   |
| Event Tracking | `POST /v1/activity-completions`; `GET /v1/me/activity-completions`; `GET /v1/me/streaks`.                                                                                                       |
| Insight        | `GET /v1/me/insights`; `GET /v1/teams/{teamId}/insights`.                                                                                                                                       |
| Notification   | Preference and private history/read routes under `/v1/me`. Production provider delivery is not implemented.                                                                                     |

Generated OpenAPI schemas are derived from controllers and request/response types; proposed-only contracts in the architecture catalog are not advertised as implemented API paths.

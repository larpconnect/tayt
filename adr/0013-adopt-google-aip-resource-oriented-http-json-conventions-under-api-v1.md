---
status: "accepted"
date: 2026-12-26
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/business.md, glossary/technical.md), Google AIPs (AIP-121, AIP-122, AIP-131, AIP-132, AIP-134, AIP-136, AIP-140, AIP-142, AIP-156, AIP-158, AIP-161), ADR-0004, ADR-0008, ADR-0010, ADR-0011, ADR-0012, and add-user-onboarding-and-profile change
informed: All Tayt contributors and agents
---

# ADR-0013: Adopt Google AIP Resource-Oriented HTTP/JSON Conventions Under `/api/v1` Alongside Spec-First OpenAPI 3.1

## Context and Problem Statement

`ADR-0004` established spec-first OpenAPI `3.1` contracts (`api/src/main/resources/openapi/openapi.json`), native `@NullMarked` Java 25 `record` DTOs, RFC 9457 `ProblemDetail` error payloads, 1:1 Spring MVC route-parity verification (`OpenApiRouteParityTest`), and JSON Schema `2020-12` wire validation (`OpenApiContractValidator`), while `ADR-0010` placed browser-for-frontend OIDC handshake and session routes under `/api/auth/*`. Prior to `add-user-onboarding-and-profile`, **Tayt** (**Skein**) exposed zero domain resource endpoints (`/healthz` and `/api/auth/*` were all literal, non-parameterized paths).

Introducing the platform's first domain resources—the **User**'s portable **Profile**, first-time onboarding completion, and the `PronounPreset` catalog—raises durable API design questions that will shape every subsequent **Profile**, **Studio**, **Event**, **Schedule**, and **Registration** endpoint:

1. Ad-hoc unversioned RPC-style routes (`PUT /api/profile`, `POST /api/onboarding`, `GET /api/profile/pronoun-presets`) risk forward-incompatible full-replacement `PUT` semantics when resources gain new optional fields, conflate pure data updates with administrative state transitions, and drift across pluralization, casing, pagination, and timestamp conventions.
2. `:test`'s `OpenApiContractValidator` previously matched HTTP responses exclusively by exact literal URI strings (`declaredStatusCodes.get(route)`), which cannot resolve concrete resource URIs against OpenAPI `3.1` templated paths (`{user}` or `{user}:completeOnboarding`).

How should **Tayt** structure its domain HTTP/JSON resource URIs, standard and custom methods, partial updates, pagination, and OpenAPI templated wire validation?

## Decision Drivers

- Follow Google's API Improvement Proposals (`google.aip.dev`) consistently across all domain resources so resource names, HTTP verbs, field masks, custom state-transition methods, pagination, and field/timestamp naming follow a well-documented industry standard.
- Route seamlessly through `ADR-0008`'s HAProxy **Front Door Proxy** (`acl is_api_subpath path_beg /api/`) and Caddy **Static Web Tier** CSP (`connect-src 'self'`) without edge proxy changes or breaking `/healthz` and `/api/auth/*`.
- Preserve `ADR-0004`'s closed OpenAPI `3.1` schemas (`additionalProperties: false`), RFC 9457 `application/problem+json` error format, `ADR-0011`'s external UUIDv4 `public_id` / internal UUIDv7 isolation, and `ADR-0012`'s `X-Trace-Id` **Correlation ID** headers.
- Prevent unintended data wipes as resources evolve (for example, when **Profile** later gains dietary restrictions, accessibility needs, and emergency contacts) by avoiding full-replacement `PUT` in favor of masked `PATCH` updates (`AIP-134`, `AIP-161`) and isolating lifecycle side effects into `:camelCaseVerb` custom methods (`AIP-136`).

## Considered Options

- Adopt Google AIP resource-oriented HTTP/JSON conventions under `/api/v1` (`AIP-121`, `AIP-122` plural `camelCase` collections, canonical `name` fields, and `users/me` alias canonicalization; `AIP-131` `Get`; `AIP-132`/`AIP-158` paginated `List`; `AIP-134`/`AIP-161` `PATCH` + `updateMask` without lifecycle side effects; `AIP-136` `POST ...:camelCaseVerb` custom methods; `AIP-140`/`AIP-142` `camelCase` field and `-Time` timestamp naming; `AIP-156` singleton resources), retaining RFC 9457 `ProblemDetail` errors (`ADR-0004`) and `/api/auth/*` BFF session routes (`ADR-0010`), and extending `:test`'s `OpenApiContractValidator` to match templated OpenAPI paths.
- Expose flat unversioned REST/RPC endpoints (`PUT /api/profile`, `POST /api/onboarding`, `GET /api/profile/pronoun-presets`) without resource `name` fields, `updateMask`, or standard `List` pagination.
- Adopt JSON:API (`application/vnd.api+json` `{ data, type, attributes, relationships }` envelopes) across `/api/v1`.

## Decision Outcome

Chosen option: "Adopt Google AIP resource-oriented HTTP/JSON conventions under `/api/v1` (`AIP-121`, `AIP-122` plural `camelCase` collections, canonical `name` fields, and `users/me` alias canonicalization; `AIP-131` `Get`; `AIP-132`/`AIP-158` paginated `List`; `AIP-134`/`AIP-161` `PATCH` + `updateMask` without lifecycle side effects; `AIP-136` `POST ...:camelCaseVerb` custom methods; `AIP-140`/`AIP-142` `camelCase` field and `-Time` timestamp naming; `AIP-156` singleton resources), retaining RFC 9457 `ProblemDetail` errors (`ADR-0004`) and `/api/auth/*` BFF session routes (`ADR-0010`), and extending `:test`'s `OpenApiContractValidator` to match templated OpenAPI paths", because it establishes a forward-compatible, uniform resource model under HAProxy's existing `/api/*` split-routing boundary and aligns `PATCH` data updates vs. `:customVerb` lifecycle transitions directly with **Tayt**'s `@Primary` vs. `@AdminDatabase` privilege separation.

- **Versioned Namespace & BFF Coexistence (`AIP-185`, `ADR-0008`, `ADR-0010`)**:
  - Domain resources reside under `/api/v1/...`, forwarded automatically to `:server` by HAProxy's `path_beg /api/` ACL. Browser OAuth/session handshake endpoints remain under `/api/auth/*` (`GET /api/auth/session`, `GET /api/auth/login/google`, `GET /api/auth/callback/google`, `POST /api/auth/logout`).
- **Resource Names, Collection Casing, & Aliases (`AIP-121`, `AIP-122`, `ADR-0011`)**:
  - Collection identifiers are plural `camelCase` ASCII nouns matching `/[a-z][a-zA-Z0-9]*/` (for example, `users`, `pronounPresets`).
  - Every domain resource representation carries a service-relative `"name"` string field (such as `"users/<public_id>/profile"` or `"pronounPresets/<uuidv7>"`), using UUIDv4 `public_id` for **Users** and **Studios** and UUIDv7 for non-privacy-sensitive entities (`ADR-0011`).
  - User-scoped paths accept the `users/me` programmatic alias alongside the authenticated **User**'s canonical UUIDv4 `public_id`, and all responses emit the canonical `"users/<public_id>/..."` resource name (`AIP-122`).
- **Singletons, Standard `Get` / `List` / `Update`, & Custom Methods (`AIP-131`, `AIP-132`, `AIP-134`, `AIP-136`, `AIP-156`, `AIP-158`, `AIP-161`)**:
  - `1:1` parent-bound resources (such as `users/{user}/profile`) are modeled as `AIP-156` singletons supporting `GET` (`GetProfile`, returning the resource directly without an envelope) and `PATCH` (`UpdateProfile`, never `PUT`), without `Create` or `Delete`.
  - Standard updates use HTTP `PATCH` with an optional comma-separated `camelCase` `updateMask` query parameter (or `*`; omitted `updateMask` defaults to populated non-empty mutable fields in the request body; empty `updateMask=` is a no-op; listing an optional field in `updateMask` with an empty/omitted value clears it) and MUST NOT trigger lifecycle state transitions (`AIP-134`).
  - Imperative state transitions and cross-boundary side effects use `AIP-136` custom `POST` methods with a literal `:<camelCaseVerb>` suffix outside the path variable brace (for example, `POST /api/v1/users/{user}:completeOnboarding`) accepting a `*Request`-shaped body and returning a `*Response` payload (or the target resource).
  - Non-singleton collections implement both `AIP-132` `List` (`GET /api/v1/<collection>?pageSize=...&pageToken=...` returning `{ "<collection>": [...], "nextPageToken": "..." }` per `AIP-158`) and `AIP-131` `Get` (`GET /api/v1/<collection>/{id}`).
- **Field Naming, Timestamps, Security, & OpenAPI Wire Validation (`AIP-140`, `AIP-142`, `ADR-0004`, `ADR-0012`)**:
  - JSON payloads use `camelCase` field names (`displayName` for human-readable labels per `AIP-140`, imperative `<verb>Time` RFC 3339 UTC strings such as `updateTime` and `completeTime` per `AIP-142`), closed OpenAPI `3.1` schemas (`additionalProperties: false`), `X-Trace-Id` **Correlation ID** headers, same-origin `Origin` / `Sec-Fetch-Site` validation on cookie-authenticated mutations (`POST`, `PATCH`, `DELETE`), and RFC 9457 `application/problem+json` error bodies (`ADR-0004`'s explicit HTTP/OpenAPI error adaptation in place of gRPC `google.rpc.Status`).
  - `:test`'s `OpenApiContractValidator` resolves concrete request paths against OpenAPI `3.1` path templates by preferring exact literal matches first, then matching `{param}` whole-segment variables and `{param}:literalVerb` custom-method segments.

### Consequences

- Good, because adding future fields to `Profile` (or future **Studio** and **Event** resources) never breaks existing `PATCH` clients using explicit or implied `updateMask` paths.
- Good, because `AIP-134` vs. `AIP-136` cleanly separates side-effect-free userland resource updates (`PATCH /api/v1/users/{user}/profile` on `@Primary` `tayt_user` RLS) from administrative lifecycle transitions (`POST /api/v1/users/{user}:completeOnboarding` on `@AdminDatabase`).
- Good, because `OpenApiRouteParityTest`, `:test` templated `OpenApiContractValidator`, and `:frontend` `openapi-typescript` enforce 1:1 compliance across Spring MVC, OpenAPI `3.1`, and TypeScript.
- Bad, because `:api` controllers and tests must implement and verify `updateMask` parsing, `users/me` alias canonicalization, and `pageSize`/`pageToken` pagination boilerplate even on small initial collections such as `pronounPresets`.
- Bad, because Spring MVC `@PostMapping` paths using `AIP-136` `:customVerb` suffixes must place `:verb` strictly outside `{variable}` braces so `PathPatternParser` does not interpret `:verb` as a path-variable regex constraint.

### Confirmation

- `OpenApiRouteParityTest` in `:api` verifies 1:1 route parity across `/healthz`, `/api/auth/*`, and all `/api/v1/*` standard and `:customVerb` endpoints.
- Unit tests in `:test` (`OpenApiContractValidatorTest`) verify exact literal precedence, `{param}` segment matching, `{param}:customVerb` matching, and undocumented-path rejection.
- WebMvc slice tests in `:api`, `:frontend` `verifyOpenApiTypes`, and `:integration` Cucumber scenarios verify `users/me` -> `users/<public_id>` canonicalization, `PATCH` + `updateMask` partial updates and field clearing, `POST ...:completeOnboarding`, and `ListPronounPresets` / `GetPronounPreset` wire conformance.

## Pros and Cons of the Options

### Google AIP resource-oriented `/api/v1` conventions + RFC 9457 `ProblemDetail` + templated OpenAPI validation

Apply Google AIP resource hierarchy, naming, `PATCH` + `updateMask`, `:customVerb` `POST`, and `pageSize`/`pageToken` pagination under `/api/v1` within `ADR-0004`'s OpenAPI `3.1` + `ProblemDetail` contract framework.

- Good, because developers and AI agents can consult unambiguous `google.aip.dev` rules whenever designing future **Studio**, **Event**, **Moment**, **Registration**, and **Packet** APIs.
- Neutral, because retaining RFC 9457 `application/problem+json` (`ADR-0004`) instead of protobuf `google.rpc.Status` preserves native Spring Boot `4.2` `ProblemDetail` and existing `/api/auth/*` error contracts.
- Bad, because non-singleton collections require both `List` (with pagination fields) and single-item `Get` endpoints from day one.

### Unversioned ad-hoc REST/RPC endpoints (`PUT /api/profile`, `POST /api/onboarding`, `GET /api/profile/pronoun-presets`)

Define bespoke flat routes and full-replacement `PUT` payloads tailored solely to the three initial **Profile** fields.

- Good, because initial controller and DTO code avoids `updateMask` and pagination parameters.
- Bad, because `PUT /api/profile` becomes backwards-incompatible as soon as new **Profile** attributes are introduced, and bespoke endpoint naming provides no repeatable standard for upcoming multi-tenant **Studio** resources.

### JSON:API (`application/vnd.api+json`) envelopes

Wrap every resource and relationship inside JSON:API `{ data: { id, type, attributes, relationships } }` documents.

- Good, because JSON:API standardizes sparse fieldsets and compound documents.
- Bad, because deeply nested `{ data, attributes }` envelopes add verbosity to `openapi.json` and SolidJS TypeScript clients without matching Google AIP conventions.

## More Information

- Related ADRs: `adr/0004-spec-first-openapi-with-dual-drift-guards.md`, `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md`, `adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md`, `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md`, `adr/0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md`
- Related change: `openspec/changes/add-user-onboarding-and-profile/design.md`
- Related specs: `openspec/changes/add-user-onboarding-and-profile/specs/user-onboarding-and-profile/spec.md`, `openspec/changes/add-user-onboarding-and-profile/specs/user-authentication/spec.md`
- Revisit trigger: When a breaking `/api/v2` major version is required (`AIP-185`), when long-running asynchronous operations (`AIP-151`) or filtering/ordering expressions (`AIP-160`) are introduced for large **Studio** rosters, or if external gRPC clients ever require protobuf transcoding alongside OpenAPI JSON.

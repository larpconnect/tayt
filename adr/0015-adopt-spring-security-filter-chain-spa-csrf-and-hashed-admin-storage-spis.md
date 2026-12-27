---
status: "accepted, supersedes ADR-0010"
date: 2026-12-27
supersedes: "ADR-0010"
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/business.md, glossary/technical.md), ADR-0002 through ADR-0014, and adopt-spring-security-foundation change
informed: All Tayt contributors and agents
---

# ADR-0015: Authenticate Browser Sessions via a Spring Security 7 `SecurityFilterChain`, `csrf.spa()`, `@AuthenticationPrincipal`, and Hashed `tayt_admin` Storage SPIs

## Context and Problem Statement

`ADR-0010` (`adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md`) initially implemented Google OIDC authentication via explicit Spring MVC `@RestController` endpoints in `:api` (`GET /api/auth/session`, `GET /api/auth/login/google`, `GET /api/auth/callback/google`, `POST /api/auth/logout`), manual `RestClient` + `spring-security-oauth2-jose` orchestration in `:server`, and custom `Origin` / `Sec-Fetch-Site` servlet filtering while forbidding `org.springframework.security..` in `:api`.

As **Tayt** (**Skein**) expands beyond initial Google OIDC sign-in toward domain `/api/v1` resources (`ADR-0013`), WebAuthn Passkeys, email Magic Links, and progressive multi-factor / step-up rules (`DESIGN.md`), revisiting `ADR-0010` is warranted for two reasons:

1. Without a Spring Security `SecurityFilterChain` and `@AuthenticationPrincipal` resolution, every domain controller and service port (`ProfileController`, `PronounPresetController`, `ProfileService`, `PronounPresetService`, and upcoming **Studio** and **Event** APIs) must extract `@Nullable String rawSessionToken` from `HttpHeaders` and couple domain application services to `AdminAuthRepository` solely to hash and resolve sessions.
2. Spring Security 7 (managed by Spring Boot `4.2.1`) natively provides WebAuthn Passkey ceremonies (`http.webAuthn(...)`), One-Time Token Magic Links (`http.oneTimeTokenLogin(...)`), OAuth2/OIDC login (`http.oauth2Login(...)`), SPA CSRF double-submit protection (`http.csrf(csrf -> csrf.spa())`), and timestamped `FactorGrantedAuthority` multi-factor authorization—whereas retaining `ADR-0010` would force custom controller, cookie, and challenge implementations for each passwordless factor.

How should **Tayt** adopt Spring Security 7 for `/api/auth/*` authentication ceremonies, `@AuthenticationPrincipal` propagation into `:api`, SPA CSRF protection, and `FactorGrantedAuthority` persistence while preserving `ADR-0004`'s spec-first OpenAPI `3.1` drift guards, `ADR-0008`'s HAProxy `/api/*` split routing, `ADR-0009`'s `HttpSession`-free 3NF–5NF hashed `tayt_admin` tables, and Java 25 virtual-thread JDBC connection discipline?

## Decision Drivers

- Leverage Spring Security 7's native `SecurityFilterChain` (`oauth2Login`, `logout`, `csrf.spa()`, `FactorGrantedAuthority`, and upcoming `webAuthn` and `oneTimeTokenLogin`) without rolling custom protocol ceremonies or cryptography.
- Eliminate raw session-token plumbing from `:api` controllers and domain service ports by permitting focused `org.springframework.security..` types in `:api` (`@AuthenticationPrincipal TaytAuthenticatedPrincipal` and `spring-security-test`) while keeping `:common`, `:database`, and `:migration` strictly Spring-Security-free.
- Keep container `HttpSession` disabled (`spring-session-jdbc` omitted) and back Spring Security's storage SPIs (`SecurityContextRepository`, `AuthorizationRequestRepository`, and future WebAuthn / OTT SPIs) with explicit 3NF–5NF `NOT NULL` tables in `tayt_admin` storing SHA-256 token digests at rest (`ADR-0009`, `ADR-0011`), persisting `FactorGrantedAuthority` timestamps across requests in `tayt_admin.user_session_factors`.
- Preserve 100% OpenAPI `3.1` spec-first coverage (`openapi.json`), wire-level JSON Schema `2020-12` validation, bidirectional route-parity enforcement across MVC and filter-owned `/api/auth/*` routes, `X-Trace-Id` **Correlation ID** headers, two-phase lock-free OIDC callback transactions, optional-at-boot Google credentials (`503` `ProblemDetail`), and anonymous `:8081` **Internal Management Port** health probes.

## Considered Options

- Configure an explicit Spring Security 7 `SecurityFilterChain` (`proxyBeanMethods = false`, container `HttpSession` disabled) in `:server` owning `/api/auth/*` protocol ceremonies (`GET /api/auth/login/{registrationId}`, `GET /api/auth/callback/{registrationId}`, `POST /api/auth/logout`, and future WebAuthn/OTT endpoints), enable `http.csrf(csrf -> csrf.spa())` (`XSRF-TOKEN` cookie + `X-XSRF-TOKEN` header) paired with `Origin` / `Sec-Fetch-Site` defense-in-depth, back `SecurityContextRepository` and `AuthorizationRequestRepository` with SHA-256-hashed 3NF–5NF `tayt_admin` tables (adding `tayt_admin.user_session_factors` for `FactorGrantedAuthority` timestamps), permit focused `org.springframework.security..` in `:api` for `@AuthenticationPrincipal TaytAuthenticatedPrincipal`, and enforce split OpenAPI route parity across `:api` (MVC routes) and `:server` (MVC + `SecurityFilterChain` ceremony routes).
- Retain `:api` `@RestController` methods for every `/api/auth/*` endpoint (preserving MVC-only `OpenApiRouteParityTest`) and invoke lower-level Spring Security Java components (`WebAuthnRelyingPartyOperations`, `OneTimeTokenService`, `NimbusJwtDecoder`) manually inside `:server` services without filter-owned ceremonies.
- Adopt Spring Security 7 `SecurityFilterChain` backed by `spring-session-jdbc` (`HttpSession` `SPRING_SESSION` and `SPRING_SESSION_ATTRIBUTES` tables), retiring `tayt_admin.user_sessions` and `tayt_admin.oauth_authorization_requests`.
- Keep `ADR-0010` as-is and implement custom Passkey and Magic Link controllers, challenge stores, and CSRF headers without `spring-boot-starter-security`.

## Decision Outcome

Chosen option: "Configure an explicit Spring Security 7 `SecurityFilterChain` (`proxyBeanMethods = false`, container `HttpSession` disabled) in `:server` owning `/api/auth/*` protocol ceremonies (`GET /api/auth/login/{registrationId}`, `GET /api/auth/callback/{registrationId}`, `POST /api/auth/logout`, and future WebAuthn/OTT endpoints), enable `http.csrf(csrf -> csrf.spa())` (`XSRF-TOKEN` cookie + `X-XSRF-TOKEN` header) paired with `Origin` / `Sec-Fetch-Site` defense-in-depth, back `SecurityContextRepository` and `AuthorizationRequestRepository` with SHA-256-hashed 3NF–5NF `tayt_admin` tables (adding `tayt_admin.user_session_factors` for `FactorGrantedAuthority` timestamps), permit focused `org.springframework.security..` in `:api` for `@AuthenticationPrincipal TaytAuthenticatedPrincipal`, and enforce split OpenAPI route parity across `:api` (MVC routes) and `:server` (MVC + `SecurityFilterChain` ceremony routes)", because it unlocks Spring Security 7's native OAuth2, Passkey, Magic Link, SPA CSRF, and MFA capabilities, removes session-cookie boilerplate from domain APIs, and preserves **Tayt**'s hashed 3NF–5NF database invariants, virtual-thread connection hygiene, and spec-first OpenAPI guarantees.

- **Supersession**: This decision supersedes `ADR-0010` (`adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md`), which remains unchanged in `adr/` as historical record.
- **`SecurityFilterChain` Ceremony Ownership & Split OpenAPI Parity (`:server` & `:api`, `ADR-0004`, `ADR-0008`)**:
  - `:server` wires an explicit `@Configuration(proxyBeanMethods = false)` `SecurityFilterChain` with container `HttpSession`, `RequestCache`, form login, and HTTP Basic disabled; maps `oauth2Login` to `/api/auth/login/{registrationId}` and `/api/auth/callback/{registrationId}` and `logout` to `POST /api/auth/logout` (`204`); permits `GET`/`HEAD` on `:8081` `/actuator/health/**` (**Liveness Probe** and **Readiness Probe**), `GET /healthz`, and `GET /api/auth/session`; requires `authenticated()` on `/api/v1/**`; and renders `401` / `403` / OAuth failures as OpenAPI-valid RFC 9457 `application/problem+json` with `X-Trace-Id` **Correlation ID** headers.
  - All `/api/auth/*` endpoints remain documented in `api/src/main/resources/openapi/openapi.json` and wire-validated by `OpenApiContractValidator`. `:api` verifies 1:1 parity between Spring MVC `RequestMappingHandlerMapping` routes and non-ceremony `openapi.json` operations, while `:server` verifies 1:1 parity across `(Spring MVC routes ∪ declared SecurityFilterChain ceremony routes)` against `100%` of `openapi.json` with zero overlap.
- **Module Boundary & Typed `@AuthenticationPrincipal` (`:api`, `ADR-0003`)**:
  - `:api` depends on BOM-managed `spring-security-core` in main scope (plus `spring-security-web`, `spring-security-test`, and `spring-boot-starter-security-test` in test scope) and defines `TaytAuthenticatedPrincipal(UserId userId, PublicUserId publicId)`. ArchUnit continues forbidding `org.springframework.security..` in `:common`, `:database`, and `:migration`.
  - `GET /api/auth/session` accepts `@AuthenticationPrincipal @Nullable TaytAuthenticatedPrincipal`, while authenticated `/api/v1/**` controllers and service ports accept non-null `TaytAuthenticatedPrincipal` directly without `rawSessionToken` parameters.
- **Hashed `tayt_admin` Storage SPIs, Two-Phase OIDC, & `FactorGrantedAuthority` Persistence (`:migration`, `:database`, `:server`, `ADR-0009`)**:
  - Flyway `V4__add_user_session_factors.sql` adds `tayt_admin.user_session_factors (token_hash, factor, issued_at)` (`ON DELETE CASCADE` from `tayt_admin.user_sessions`, zero grants to `tayt_user`).
  - `DatabaseSecurityContextRepository` hashes `tayt_session` with SHA-256, persists and reloads `TaytAuthenticatedPrincipal` plus `FactorGrantedAuthority` timestamps (`FACTOR_AUTHORIZATION_CODE`, and future `FACTOR_WEBAUTHN` / `FACTOR_OTT`), and clears stale `tayt_session` cookies.
  - `DatabaseAuthorizationRequestRepository` and lazy, optional-at-boot OIDC client wiring preserve `ADR-0010`'s `tayt_oauth_state` `browser_binding_hash` Login CSRF defense, bounded `Caffeine` discovery/JWKS caching with HTTPS enforcement, split TX 1 (`DELETE ... RETURNING` handshake) / lock-free `RestClient` + `NimbusJwtDecoder` (`azp`, `nonce`, `email_verified`) / TX 2 (**User** + session + factor provisioning), discarded upstream Google tokens, and `400`/`401`/`409`/`503` `ProblemDetail` semantics.
- **SPA CSRF (`csrf.spa()`) + Fetch-Metadata Defense-in-Depth (`:server`, `:frontend`)**:
  - `http.csrf(csrf -> csrf.spa())` issues a non-`HttpOnly`, `SameSite=Lax; Path=/` `XSRF-TOKEN` cookie (`Secure` when `publicBaseUrl` uses `https://`) and validates `X-XSRF-TOKEN` (XOR BREACH masking applies to parameter/request-attribute tokens; the plain `XSRF-TOKEN` cookie value is echoed verbatim in the `X-XSRF-TOKEN` header) alongside `SameOriginRequestValidator` (`Origin` / `Sec-Fetch-Site`) on mutating requests, while `:frontend` reads `XSRF-TOKEN` and sends `X-XSRF-TOKEN` on `POST` and `PATCH` calls.

### Consequences

- Good, because upcoming WebAuthn Passkeys (`http.webAuthn(...)`), Magic Links (`http.oneTimeTokenLogin(...)`), additional OAuth2/OIDC providers, and time-bounded or multi-factor `FactorGrantedAuthority` authorization rules plug directly into `:server`'s `SecurityFilterChain` and `tayt_admin.user_session_factors` without redesigning session or controller layers.
- Good, because domain controllers and services in `:api` and `:server` receive a pre-authenticated, **Null-Marked** `TaytAuthenticatedPrincipal` and no longer depend on raw cookie strings or `AdminAuthRepository` session lookups.
- Good, because raw session tokens, OAuth state/binding tokens, and future one-time tokens remain SHA-256 hashed at rest in `tayt_admin` with zero `HttpSession` serialized blobs, zero stored upstream Google tokens, and zero JDBC connections held across outbound OIDC HTTP calls.
- Bad, because mutating HTTP clients (`:frontend` and integration HTTP probes) must echo the `XSRF-TOKEN` cookie in `X-XSRF-TOKEN`, and OpenAPI route-parity verification now spans two coordinated tests (`:api` MVC parity and `:server` combined MVC + filter-ceremony parity).
- Bad, because `:server` explicitly wires lazy OAuth2 client adapters and custom `ProblemDetail` entry-point/failure handlers rather than relying on Spring Boot's eager startup `spring.security.oauth2.client.provider.*.issuer-uri` property auto-configuration.

### Confirmation

- `MigrationScriptContractTest` in `:migration` verifies `V4__add_user_session_factors.sql` `NOT NULL`, hash-length, trimmed `factor`, cascading FK, and zero-`tayt_user`-grant invariants.
- `OpenApiRouteParityTest` in `:api` and `ServerOpenApiRouteParityTest` in `:server` verify 1:1 OpenAPI route parity across all Spring MVC and `SecurityFilterChain` endpoints with zero undocumented or overlapping routes.
- ArchUnit in `:integration` verifies zero `org.springframework.security..` imports in `:common`, `:database`, and `:migration` while verifying `:api` and `:database` mutual independence.
- Layer 1 unit/slice tests (`:database`, `:api`, `:server`, `:frontend`) and `:integration` Cucumber + Testcontainers Chromium and PostgreSQL ACL suites verify end-to-end Google OIDC login, `tayt_admin.user_session_factors` (`FACTOR_AUTHORIZATION_CODE`) persistence and `tayt_user` denial, `XSRF-TOKEN` / `X-XSRF-TOKEN` SPA CSRF enforcement, anonymous `:8081` probe responses, onboarding, **Profile** `PATCH` updates, and logout revocation.

## Pros and Cons of the Options

### Explicit Spring Security 7 `SecurityFilterChain` + `csrf.spa()` + `@AuthenticationPrincipal` + hashed `tayt_admin` storage SPIs

Use Spring Security 7's native filter ceremonies under `/api/auth/*`, `csrf.spa()`, `@AuthenticationPrincipal` in `:api`, SHA-256-hashed 3NF–5NF `tayt_admin` SPI repositories (including `user_session_factors`), and split OpenAPI route-parity guards.

- Good, because Spring Security 7 handles ceremony lifecycles, CSRF token masking, WebAuthn4J integration, OTT consumption, and `FactorGrantedAuthority` evaluation natively.
- Good, because `tayt_admin` preserves strict 3NF–5NF schema isolation and hashed-at-rest secret hygiene with zero `HttpSession` state.
- Bad, because `:server` maintains thin JDBC adapters for Spring Security's `SecurityContextRepository` and `AuthorizationRequestRepository` SPIs and a combined route-parity test.

### `:api` `@RestController` wrappers calling lower-level Spring Security components manually

Keep every `/api/auth/*` route as an MVC `@RestController` method and invoke Spring Security helper classes imperatively from `:server` services.

- Good, because a single MVC-only `OpenApiRouteParityTest` in `:api` inspects all routes via `RequestMappingHandlerMapping`.
- Bad, because bypassing `http.oauth2Login()`, `http.webAuthn()`, `http.oneTimeTokenLogin()`, and `http.logout()` forces custom controller, cookie, CSRF, and error-translation orchestration for every new authentication mechanism.

### Spring Security 7 `SecurityFilterChain` backed by `spring-session-jdbc` (`HttpSession`)

Use Spring Security's default `HttpSession*Repository` implementations backed by `SPRING_SESSION` and `SPRING_SESSION_ATTRIBUTES`.

- Good, because Spring Session supplies pre-built JDBC repositories for `HttpSession`-backed security contexts and ceremony challenges.
- Bad, because it stores raw unhashed session identifiers and serialized attribute blobs in PostgreSQL, writes anonymous database session rows on unauthenticated login/passkey initiation, and breaks `ADR-0009`'s 3NF–5NF schema discipline.

### Retain `ADR-0010` custom BFF controllers without Spring Security

Continue maintaining bespoke MVC controllers, cookie parsers, and origin filters for OIDC and future Passkeys / Magic Links.

- Good, because no new Spring Security starter dependencies or `XSRF-TOKEN` client headers are introduced.
- Bad, because domain controllers/services stay polluted with `rawSessionToken` plumbing and implementing WebAuthn Passkeys, Magic Links, and step-up MFA requires high-risk custom security code.

## More Information

- Supersedes: `adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md`
- Related ADRs: `adr/0002-centralize-versions-in-catalog-and-platforms.md`, `adr/0003-explicit-spring-module-configuration.md`, `adr/0004-spec-first-openapi-with-dual-drift-guards.md`, `adr/0006-three-tier-postgresql-role-and-schema-isolation.md`, `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md`, `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md`, `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md`, `adr/0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md`, `adr/0013-adopt-google-aip-resource-oriented-http-json-conventions-under-api-v1.md`, `adr/0014-expose-read-only-admin-tables-to-userland-and-decompose-optional-profile-facts.md`
- Related change: `openspec/changes/adopt-spring-security-foundation/design.md`
- Related specs: `openspec/changes/adopt-spring-security-foundation/specs/user-authentication/spec.md`, `openspec/changes/adopt-spring-security-foundation/specs/user-onboarding-and-profile/spec.md`, `openspec/changes/adopt-spring-security-foundation/specs/database-migrations/spec.md`, `openspec/changes/adopt-spring-security-foundation/specs/module-dependency-graph/spec.md`
- Revisit trigger: When WebAuthn Passkeys (`http.webAuthn(...)`) and One-Time Token Magic Links (`http.oneTimeTokenLogin(...)`) add their `tayt_admin` credential/challenge/token SPI tables in follow-up slices, when bounded L1/L2 caching (`:cache`) fronts `DatabaseSecurityContextRepository`, or when multi-factor step-up policies (`AllRequiredFactorsAuthorizationManager`) are enforced on administrative **Studio** ownership actions.

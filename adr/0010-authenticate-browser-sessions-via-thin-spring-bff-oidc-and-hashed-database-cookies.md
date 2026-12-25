---
status: "accepted"
date: 2026-12-25
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/technical.md), ADR-0002, ADR-0003, ADR-0004, ADR-0008, and add-google-oidc-login change
informed: All Tayt contributors and agents
---

# ADR-0010: Authenticate Browser Sessions via Thin-Spring `/api/auth/*` BFF OIDC Controllers, `NimbusJwtDecoder`, and Hashed Database Session Cookies

## Context and Problem Statement

**Tayt** (**Skein**) serves its SolidJS web **App** from a read-only Caddy **Static Web Tier** behind HAProxy split routing (`ADR-0008`, forwarding `/healthz`, `/api`, and `/api/*` to `:server`) while enforcing strict one-to-one parity between Spring MVC controller mappings in `:api` and `api/src/main/resources/openapi/openapi.json` (`ADR-0004`, `OpenApiRouteParityTest`). Adding Google OIDC login presents an integration tension:

1. Spring Boot's full `spring-boot-starter-security-oauth2-client` intercepts `/oauth2/authorization/*` and `/login/oauth2/code/*` inside Servlet filters outside `RequestMappingHandlerMapping` (breaking `OpenApiRouteParityTest` and requiring extra non-`/api/*` HAProxy rules), pulls `org.springframework.security..` across module boundaries, and defaults to `HttpSession` state rather than **Tayt**'s 3NF–5NF PostgreSQL tables.
2. Performing outbound OIDC token and JWKS HTTP exchanges inside a single `@Transactional` callback would hold scarce HikariCP connections open across external Google latency on Java 25 virtual threads, while persisting Google `access_token` / `refresh_token` values or issuing unrevocable client-side JWT session cookies creates avoidable credential and revocation risks.

How should **Tayt** expose browser OIDC login endpoints, validate OIDC tokens, manage browser sessions, and test the end-to-end redirect flow hermetically?

## Decision Drivers

- Keep 100% of public HTTP authentication endpoints under `/api/auth/*` as explicit Spring MVC controllers in `:api` documented in `openapi.json` and verified by `OpenApiRouteParityTest` with zero new HAProxy path rules or Caddy CSP changes (only preserving backend `503 application/problem+json` responses through HAProxy).
- Use battle-tested standard cryptographic verification (`spring-security-oauth2-jose` `NimbusJwtDecoder`) and bounded in-memory OIDC metadata/decoder caching (`Caffeine`) confined strictly to `:server`, preserving `:api` and `:database` mutual independence and Spring-Security-free boundaries (`ADR-0003`).
- Prevent Login CSRF via a browser-bound `HttpOnly; SameSite=Lax; Path=/api/auth/callback/google` correlation cookie (`tayt_oauth_state`) hashed into `tayt_admin.oauth_authorization_requests.browser_binding_hash`, never hold a PostgreSQL transaction or connection open across outbound OIDC Discovery, token, or JWKS HTTPS requests, and discard upstream Google access/refresh tokens immediately after authentication.
- Support immediate server-side session revocation on logout, graceful credential-free local `docker compose up` startup (failing closed with `503` `ProblemDetail` when login is attempted without Google credentials or when upstream OIDC endpoints are unavailable), and hermetic Testcontainers Chromium verification in `:integration`.

## Considered Options

- Explicit Thin-Spring `/api/auth/*` BFF MVC controllers in `:api` (`GET /api/auth/session`, `GET /api/auth/login/google`, `GET /api/auth/callback/google`, `POST /api/auth/logout`) backed in `:server` by `RestClient`, `Caffeine` discovery/JWKS decoder caching, and `spring-security-oauth2-jose` (`NimbusJwtDecoder`), split two-phase `@AdminDatabase` callback transactions around lock-free HTTP exchange, browser-bound `tayt_oauth_state` Login CSRF correlation cookies, discarded upstream Google tokens, SHA-256-hashed opaque `HttpOnly; SameSite=Lax` session cookies in `tayt_admin.user_sessions`, and an in-network RS256 OIDC provider stub container in `:integration`.
- Full `spring-boot-starter-security-oauth2-client` `SecurityFilterChain` remapped to `/api/auth/*` with custom JDBC adapters for `AuthorizationRequestRepository`, `OAuth2AuthorizedClientService`, and `SecurityContextRepository`, exempting filter-only endpoints from `OpenApiRouteParityTest`.
- SPA-driven OIDC PKCE in `:frontend` (storing tokens in browser memory/`localStorage` or exchanging self-issued stateless JWT cookies without `tayt_admin.user_sessions`).

## Decision Outcome

Chosen option: "Explicit Thin-Spring `/api/auth/*` BFF MVC controllers in `:api` (`GET /api/auth/session`, `GET /api/auth/login/google`, `GET /api/auth/callback/google`, `POST /api/auth/logout`) backed in `:server` by `RestClient`, `Caffeine` discovery/JWKS decoder caching, and `spring-security-oauth2-jose` (`NimbusJwtDecoder`), split two-phase `@AdminDatabase` callback transactions around lock-free HTTP exchange, browser-bound `tayt_oauth_state` Login CSRF correlation cookies, discarded upstream Google tokens, SHA-256-hashed opaque `HttpOnly; SameSite=Lax` session cookies in `tayt_admin.user_sessions`, and an in-network RS256 OIDC provider stub container in `:integration`", because it keeps every HTTP route OpenAPI-governed and HAProxy-compatible, confines security JOSE and caching dependencies to `:server`, defends against Login CSRF, avoids holding JDBC connections during remote I/O, eliminates stored third-party token liability, and proves the full browser redirect loop hermetically in Docker.

- **OpenAPI-Governed `/api/auth/*` Surface (`:api`)**: `AuthController` exposes `GET /api/auth/session` (returning HTTP `200` with `authenticated` and `googleLoginEnabled` flags so signed-out loads never emit `401` browser console errors), `GET /api/auth/login/google` (`302` redirect with PKCE `S256`, `state`, `nonce`, and `Set-Cookie` for the `HttpOnly; SameSite=Lax; Path=/api/auth/callback/google` `tayt_oauth_state` correlation cookie, or `503` `ProblemDetail` when unconfigured), `GET /api/auth/callback/google` (`302` to `/` + `Set-Cookie` setting `tayt_session` and expiring `tayt_oauth_state`, or `400`/`401`/`503` `application/problem+json` with optional `Set-Cookie` expiring `tayt_oauth_state`), and `POST /api/auth/logout` (`204` with `Origin` / `Sec-Fetch-Site` CSRF validation), delegating via an `AuthService` port interface.
- **Confined JOSE Crypto, `Caffeine` Caching & Two-Phase Callback (`:server`)**: `:server` depends on BOM-managed `spring-security-oauth2-jose` (enforced via ArchUnit as forbidden in `:common`, `:api`, `:database`, and `:migration`) and BOM-managed `caffeine` for bounded in-memory caching of OIDC Discovery metadata and `NimbusJwtDecoder` instances. Discovery enforces HTTPS-only `authorization_endpoint`, `token_endpoint`, and `jwks_uri` whenever the configured issuer URI uses `https://`. Callback processing commits TX 1 (`DELETE ... RETURNING` on `tayt_admin.oauth_authorization_requests` matching both `state_hash` and the SHA-256 `browser_binding_hash` of `tayt_oauth_state`) before calling the OIDC token/JWKS endpoints via timeout-bounded `RestClient` and `NimbusJwtDecoder` (`RS256` signature, `iss`, `aud`, multi-audience `azp` matching `client_id`, `exp`, `nonce`, `email_verified = true`), translates upstream discovery/token/JWKS outages to HTTP `503` `application/problem+json` (preserved untouched by HAProxy's `http-after-response` guard), discards Google's `access_token` and `refresh_token`, and executes TX 2 to provision/resolve the **User** and store `SHA-256(rawCookieToken)` in `tayt_admin.user_sessions`.
- **Optional-at-Boot Config & Hermetic Browser E2E (`:integration`)**: `compose.yaml` passes optional `TAYT_AUTH_GOOGLE_*` and `TAYT_PUBLIC_BASE_URL` variables without breaking credential-free startup, while `:integration` attaches an ephemeral-RS256 OIDC stub container on `tayt-internal` (`TAYT_AUTH_GOOGLE_ISSUER_URI`) driven end-to-end by Testcontainers Chromium.

### Consequences

- Good, because `OpenApiRouteParityTest`, `:frontend`'s `verifyOpenApiTypes`, and `docker/frontend/Caddyfile` CSP all work seamlessly with zero special-case exemptions, while `docker/haproxy/haproxy.cfg` only excludes backend `application/problem+json` responses from its `502`/`503`/`504` -> `500` gateway status rewrite so intentional `:server` `503` ProblemDetails on `/api/auth/*` pass through intact.
- Good, because browser-bound `tayt_oauth_state` cookies block Login CSRF, raw session tokens and upstream Google OAuth tokens never exist at rest in PostgreSQL, and `POST /api/auth/logout` revokes sessions immediately.
- Good, because developers can boot `docker compose up --build` locally with only the four database **Ephemeral Credential** exports and add Google OAuth credentials only when testing live Google login.
- Bad, because `:server` owns explicit orchestration code for OAuth `state`/`nonce`/PKCE/browser-binding correlation, `azp` validation, `Origin`/`Sec-Fetch-Site` validation, and cookie serialization rather than delegating filter lifecycle implicitly to `spring-boot-starter-security-oauth2-client`.

### Confirmation

- `OpenApiRouteParityTest` and WebMvc wire-validation tests in `:api` verify 1:1 parity and closed-schema conformance across all `/api/auth/*` endpoints.
- ArchUnit in `:integration` verifies zero `org.springframework.security..` imports in `:common`, `:api`, `:database`, and `:migration`.
- Cucumber + Testcontainers Chromium scenarios in `:integration` execute the complete click-to-login redirect, browser-binding `tayt_oauth_state` Login CSRF protection, PKCE + `nonce` + RS256 JWKS/`azp` verification, HAProxy `503 application/problem+json` preservation, cookie issuance, signed-in DOM transition, and logout revocation flow against the Compose stack.

## Pros and Cons of the Options

### Thin-Spring `/api/auth/*` MVC controllers + `NimbusJwtDecoder` + hashed DB session cookies

Expose explicit MVC endpoints in `:api`, verify OIDC tokens with `RestClient` + `NimbusJwtDecoder` in `:server` across split transactions, and persist SHA-256 session hashes in `tayt_admin.user_sessions`.

- Good, because it preserves Thin-Spring explicit wiring (`ADR-0003`), strict OpenAPI route parity (`ADR-0004`), virtual-thread connection hygiene, and immediate session revocation.
- Neutral, because `spring-security-oauth2-jose` still supplies standard Nimbus JWKS key rotation and JWT signature validation without custom cryptography.
- Bad, because adding future OAuth2 protocol extensions (such as non-OIDC pure OAuth2 providers lacking ID Tokens) requires explicit per-provider user-info adapters in `:server`.

### Full `spring-boot-starter-security-oauth2-client` Servlet filter chain

Configure Spring Security's OAuth2 Login filters under `/api/auth/*` with custom JDBC repositories.

- Good, because Spring Security supplies built-in filter implementations for OAuth2 redirects and CSRF tokens.
- Bad, because filter-handled endpoints sit outside Spring MVC `RequestMappingHandlerMapping` (requiring carve-outs in `OpenApiRouteParityTest`), encourage `HttpSession` coupling, and complicate optional-at-boot startup when client credentials are absent.

### Browser-side SPA OIDC PKCE or stateless JWT cookies

Run OIDC token exchange directly in `:frontend` or store signed JWTs directly in browser cookies without `tayt_admin.user_sessions`.

- Good, because `:server` avoids database session lookups on authenticated requests.
- Bad, because browser-held tokens widen XSS exposure and require cross-origin OIDC CORS coordination against Caddy's strict `connect-src 'self'` CSP, while stateless JWT cookies cannot be revoked immediately on logout.

## More Information

- Related ADRs: `adr/0002-centralize-versions-in-catalog-and-platforms.md`, `adr/0003-explicit-spring-module-configuration.md`, `adr/0004-spec-first-openapi-with-dual-drift-guards.md`, `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md`, `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md`
- Related change: `openspec/changes/add-google-oidc-login/design.md`
- Related specs: `openspec/changes/add-google-oidc-login/specs/user-authentication/spec.md`, `openspec/changes/add-google-oidc-login/specs/frontend-application/spec.md`, `openspec/changes/add-google-oidc-login/specs/serving-infrastructure/spec.md`
- Revisit trigger: When offline delegated third-party API calls require encrypted token storage, when multi-node caching (`:cache` / Caffeine L1 session lookup) fronts `tayt_admin.user_sessions`, or when passwordless magic-link authentication joins OIDC under `/api/auth/*`.

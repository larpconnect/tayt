## Context

**Tayt** (**Skein**) currently implements Google OIDC login, hashed database session cookies, and same-origin request validation via custom Spring MVC controllers and Servlet filters (`ADR-0010`: `AuthController`, `ApiSecurityHeadersFilter`, `ApiMutationGuardFilter`, `SameOriginRequestValidator`, and `DefaultAuthService` using `RestClient` + `spring-security-oauth2-jose` `NimbusJwtDecoder`). Because no Spring Security `SecurityFilterChain` exists:

1. Domain controllers and service ports (`ProfileController`, `PronounPresetController`, `ProfileService`, `PronounPresetService`) must extract `@Nullable String rawSessionToken` from `HttpHeaders` on every call and inject `AdminAuthRepository` into domain services solely to hash and resolve sessions.
2. Upcoming passwordless authentication methods planned in `DESIGN.md`—WebAuthn Passkeys (`http.webAuthn(...)`) and email Magic Links (`http.oneTimeTokenLogin(...)`), plus progressive multi-factor / step-up rules (`FactorGrantedAuthority`)—already ship natively in Spring Security 7 (managed by Spring Boot `4.2.1`), whereas keeping `ADR-0010` would force custom filter, challenge, and ceremony implementations for every factor.

Prior in-force repository ADRs reviewed before authoring this design (all fourteen `accepted`, none previously superseded):
- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`): Enforces Spotless, Checkstyle (`500` file SLOC, `50` method SLOC, `10` cyclomatic complexity, `200` NPath complexity), ErrorProne + NullAway (**Null-Marked**), SpotBugs + FindSecBugs, and JaCoCo (`85%` line / `90%` branch).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`): Centralizes external coordinates in `gradle/libs.versions.toml` (**Version Catalog**) constrained via `:parent` and `:bom` **Java Platforms**.
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`): Confines library modules (`:api`, `:database`) to at most one explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** each, assembled exclusively at `:server` (**Module Composition Root**).
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`): Governs `api/src/main/resources/openapi/openapi.json` (`3.1.0`), closed JSON schemas (`additionalProperties: false`), RFC 9457 `ProblemDetail` errors, route-parity verification, and JSON Schema `2020-12` wire validation.
- `adr/0005-standalone-spring-free-flyway-migration-cli.md` (`accepted`): Executes Flyway SQL migrations in `:migration` as role `tayt` before scrubbing migration credentials and launching `:server`.
- `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` (`accepted`): Establishes `tayt`, `tayt_admin` (`@AdminDatabase` pool), and `tayt_user` (`@Primary` pool with opt-in `GRANT SELECT` visibility on `tayt_admin`).
- `adr/0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md` (`accepted`) and `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md` (`accepted`): Govern `:frontend` OpenAPI TypeScript drift verification, Vitest `85%` / `90%` coverage gates, Caddy **Static Web Tier** (`default-src 'self'` CSP), and HAProxy **Front Door Proxy** split routing (`path_beg /api/` -> `server:8080`, preserving backend `503 application/problem+json` statuses).
- `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md` (`accepted`): Partitions `NOT NULL` 3NF–5NF identity tables across RLS-enforced `tayt_user` and schema-isolated `tayt_admin` (`oauth_providers`, `oauth_identities`, `oauth_authorization_requests`, `user_sessions`).
- `adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md` (`accepted`, **flagged for supersession by this design**): Previously rejected `SecurityFilterChain` in favor of MVC-only `/api/auth/*` controllers and confined `org.springframework.security..` exclusively to `:server`.
- `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md` (`accepted`): Enforces internal UUIDv7 entity keys (`UserId`, `EntityId`) and external UUIDv4 `PublicUserId` identifiers without sequential IDs.
- `adr/0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md` (`accepted`): Standardizes `:server` ECS JSON stdout logging and `X-Trace-Id` **Correlation ID** response headers.
- `adr/0013-adopt-google-aip-resource-oriented-http-json-conventions-under-api-v1.md` (`accepted`) and `adr/0014-expose-read-only-admin-tables-to-userland-and-decompose-optional-profile-facts.md` (`accepted`): Establish Google AIP `/api/v1` endpoints, templated `OpenApiContractValidator` matching, read-only `tayt_admin` lifecycle/reference tables (`user_onboarding_completions`, `pronoun_presets`), and `1:0..1` **Profile** projections.

### C4 Architecture Views (Strict C4 Notation)

#### Level 2 — C4 Container Diagram (`Tayt` Spring Security 7 BFF Filter Chain, SPA CSRF, and Hashed `tayt_admin` SPI Slice)

```mermaid
flowchart TB
  userActor["User / Browser Visitor
[Person]
Initiates Google OIDC login, completes onboarding, edits Profile, and signs out using HttpOnly tayt_session + readable XSRF-TOKEN cookies"]

  googleOidc["Google OIDC Provider
[External System: accounts.google.com]
Authenticates Google accounts and issues RS256-signed ID Tokens"]

  cucumberRunner["Cucumber + Testcontainers Runner (:integration)
[External Test System: JUnit 6 / Cucumber / Testcontainers / ArchUnit]
Drives Chromium OIDC + CSRF + Profile flows, validates OpenAPI wire responses, and audits PostgreSQL ACLs & module boundaries"]

  chromiumBrowser["Headless Chromium Browser
[External Test Container: selenium/standalone-chromium]
Executes end-to-end OIDC redirect, XSRF-TOKEN / X-XSRF-TOKEN mutations, onboarding, Profile PATCH, and logout"]

  subgraph taytSystem["Tayt [Software System]"]
    haproxy["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Published on :8080; blocks /actuator/* (403); forwards /healthz, /api/auth/*, and /api/v1/* to server:8080 (preserving application/problem+json 503s); forwards static paths to frontend:8080"]

    frontendStatic["Static Web Tier (frontend)
[Container: Caddy 2.11 Alpine, non-root & read-only]
Serves SolidJS App reading XSRF-TOKEN cookie and sending X-XSRF-TOKEN on POST /api/auth/logout, POST :completeOnboarding, and PATCH /profile"]

    serverContainer["Tayt Application Container (server)
[Container: Java 25 LTS Runtime Image]
Runs pre-launch :migration (V1..V4 DDL), then Spring Boot 4.2 + Spring Security 7 :server on :8080 (API + SecurityFilterChain) and :8081 (Internal Management Port probes)"]

    database["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 + PostGIS 3.7]
Hosts schema-isolated tayt_admin (oauth_*, user_sessions, V4 user_session_factors, user_onboarding_completions, pronoun_presets) and forced-RLS tayt_user (users, user_profiles*, user_emails*)"]
  end

  userActor -->|"GET /, GET /api/auth/session, GET /api/auth/login/google, POST /api/auth/logout, & /api/v1/* [HTTP(S), JSON, tayt_session & XSRF-TOKEN]"| haproxy
  userActor <-->|"OIDC 302 redirect & callback [HTTPS]"| googleOidc
  haproxy -->|"Forwards / and static assets [HTTP :8080]"| frontendStatic
  haproxy -->|"Forwards /healthz, /api/auth/*, /api/v1/* [:8080] & probes liveness [:8081]"| serverContainer
  serverContainer -->|"V1..V4 DDL (tayt), OIDC/session/factor TXs (tayt_admin), & RLS userland queries (tayt_user) [JDBC :5432]"| database
  cucumberRunner -->|"Automates browser, HTTP probes & SQL audits [WebDriver / HTTP / psql]"| chromiumBrowser
  chromiumBrowser -->|"Navigates http://haproxy:8080/ [HTTP]"| haproxy
```

#### Level 3 — C4 Component Diagram (`:server`, `:api`, and `:database` Spring Security 7 Seam)

```mermaid
flowchart TB
  haproxyEdge["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]"]

  oidcEndpoint["OIDC Provider Endpoints
[External System: Discovery, Token & JWKS HTTPS]"]

  pgDb["PostgreSQL 19 Database
[Container: Schemas tayt_admin & tayt_user]"]

  subgraph serverJvm["Runtime Server Process (:server — Spring Boot 4.2 & Spring Security 7 on Java 25 Virtual Threads)"]
    subgraph serverSecurity[":server Security & Orchestration (org.larpconnect.tayt.server)"]
      filterChain["TaytSecurityConfiguration (SecurityFilterChain)
[Component: Explicit @Configuration(proxyBeanMethods = false)]
Disables HttpSession; enforces security headers, X-Trace-Id correlation, csrf.spa() + SameOrigin filter, oauth2Login (/api/auth/login/*, /api/auth/callback/*), logout (/api/auth/logout), anonymous :8081 probes, and ProblemDetail 401/403 handlers"]

      secContextRepo["DatabaseSecurityContextRepository
[Component: Spring Security SecurityContextRepository]
Hashes tayt_session cookie with SHA-256, loads/saves TaytAuthenticatedPrincipal + FactorGrantedAuthority timestamps in tayt_admin.{user_sessions, user_session_factors}, and clears stale cookies"]

      authReqRepo["DatabaseAuthorizationRequestRepository & Lazy OIDC Client Adapter
[Component: AuthorizationRequestRepository + OAuth2 Client Components]
Stores state_hash & tayt_oauth_state browser_binding_hash (TX 1), enforces login @ConcurrencyLimit & optional-at-boot 503 guard, verifies RS256 ID Token + azp/nonce outside DB TX, and provisions User + FACTOR_AUTHORIZATION_CODE session (TX 2)"]

      domainServices["DefaultAuthSessionService, DefaultProfileService & DefaultPronounPresetService
[Component: IOSP-Lite Application Services]
Consume pre-authenticated TaytAuthenticatedPrincipal directly (zero rawSessionToken hashing in Profile/Pronoun services)"]
    end

    subgraph apiModule[":api Module (org.larpconnect.tayt.api)"]
      mvcControllers["HealthzController, AuthController (/api/auth/session), ProfileController & PronounPresetController
[Component: Spring MVC @RestControllers + ApiBodyGuardFilter]
Inject @AuthenticationPrincipal TaytAuthenticatedPrincipal; enforce 32 KB JSON body limit & AIP validation; expose AuthCeremonyRoutes metadata for split OpenAPI parity"]

      apiPorts["TaytAuthenticatedPrincipal, AuthSessionService, ProfileService & PronounPresetService
[Component: @NullMarked Principal Record, Ports & AIP DTOs]
Typed caller identity (UserId + PublicUserId) and OpenAPI 3.1 contract records"]
    end

    subgraph dbModule[":database Module (org.larpconnect.tayt.database — Spring-Security-Free)"]
      adminAuthRepo["AdminAuthRepository
[Component: @AdminDatabase JdbcClient Adapter]
Executes atomic handshake save/consume, OIDC User provisioning, session + user_session_factors persistence/lookup, and onboarding completion"]

      userRepos["UserAccountRepository & PronounPresetRepository
[Component: @Primary RLS JdbcClient Adapters]
Executes RLS-scoped session snapshots, Profile reads/PATCHes, and read-only pronoun_presets queries"]
    end
  end

  haproxyEdge -->|"All HTTP requests (:8080 & :8081)"| filterChain
  filterChain -->|"Loads/saves session context"| secContextRepo
  filterChain -->|"GET /api/auth/login/* & /api/auth/callback/*"| authReqRepo
  filterChain -->|"Permitted & authenticated MVC dispatches"| mvcControllers
  mvcControllers -->|"Calls typed ports"| apiPorts
  domainServices -.->|"Implements"| apiPorts
  secContextRepo -->|"SHA-256 session & factor queries"| adminAuthRepo
  authReqRepo -->|"TX 1 handshake & TX 2 provisioning"| adminAuthRepo
  authReqRepo -->|"Lock-free RestClient token & JWKS"| oidcEndpoint
  domainServices -->|"RLS reads/PATCHes & atomic onboarding"| userRepos
  domainServices -->|"Initial :completeOnboarding TX"| adminAuthRepo
  adminAuthRepo -->|"adminDataSource (tayt_admin)"| pgDb
  userRepos -->|"userDataSource (tayt_user + set_config)"| pgDb
```

#### Dynamic View — Spring Security 7 OIDC Callback (`FactorGrantedAuthority`) Followed by SPA CSRF-Protected Mutation

```mermaid
sequenceDiagram
  actor User as Browser Visitor
  participant App as SolidJS App (/)
  participant Chain as :server SecurityFilterChain
  participant MVC as :api MVC Controllers
  participant OIDC as Google OIDC (Token + JWKS)
  participant AdminDB as PostgreSQL (@AdminDatabase tayt_admin)
  participant UserDB as PostgreSQL (@Primary tayt_user + RLS)

  User->>Chain: GET /api/auth/callback/google?code=...&state=... (Cookie: tayt_oauth_state)
  Chain->>AdminDB: TX 1 (DatabaseAuthorizationRequestRepository): DELETE oauth_authorization_requests matching state_hash + browser_binding_hash RETURNING nonce, pkce_code_verifier
  Chain->>OIDC: Lock-free HTTPS POST token (PKCE code_verifier) + cached JWKS RS256/azp/nonce verification (discarding access/refresh tokens)
  Chain->>AdminDB: TX 2: Provision/resolve User + INSERT tayt_admin.user_sessions & tayt_admin.user_session_factors ('FACTOR_AUTHORIZATION_CODE', issued_at)
  Chain-->>User: 302 Location: / + Set-Cookie: tayt_session=<raw> + expire tayt_oauth_state + clear pre-auth XSRF-TOKEN

  User->>App: Browser loads /
  App->>Chain: GET /api/auth/session (Cookie: tayt_session)
  Chain->>AdminDB: DatabaseSecurityContextRepository resolves token_hash -> TaytAuthenticatedPrincipal + FactorGrantedAuthority
  Chain->>MVC: Dispatch with @AuthenticationPrincipal TaytAuthenticatedPrincipal
  MVC->>UserDB: UserRlsTransactionRunner SELECT account snapshot + onboarding status
  MVC-->>App: 200 {"authenticated": true, ...} + Set-Cookie: XSRF-TOKEN=<csrf>

  User->>App: Submits onboarding or Profile edit
  App->>Chain: POST /api/v1/users/me:completeOnboarding (Cookie: tayt_session, XSRF-TOKEN; Header: X-XSRF-TOKEN, Origin)
  Chain->>Chain: Validate CsrfFilter (csrf.spa() XOR token) + SameOriginRequestValidator + active TaytAuthenticatedPrincipal
  Chain->>MVC: Dispatch to ProfileController(@AuthenticationPrincipal TaytAuthenticatedPrincipal)
  MVC->>AdminDB: Atomic onboarding + Profile persistence
  MVC-->>App: 200 CompleteOnboardingResponse (with X-Trace-Id)
```

#### Architecture Diagram Summary
- **Boundaries & Edge Compatibility**: Keeping OAuth2 login, callback, and logout ceremonies mapped to `/api/auth/login/{registrationId}`, `/api/auth/callback/{registrationId}`, and `POST /api/auth/logout` preserves 100% compatibility with HAProxy's existing `/api/*` routing rule and `503 application/problem+json` pass-through (`ADR-0008`) as well as Caddy's `connect-src 'self'` CSP.
- **Module Responsibilities**: `:database` and `:common` remain completely free of `org.springframework.security..`; `:api` owns `openapi.json`, `TaytAuthenticatedPrincipal`, MVC controllers using `@AuthenticationPrincipal`, typed service ports, and `ApiBodyGuardFilter`; `:server` owns the `SecurityFilterChain`, `tayt_admin` storage SPI adapters, OIDC verification/provisioning wiring, and SPA CSRF + `ProblemDetail` security handlers.
- **Key Relationships**: Every authenticated request resolves its `tayt_session` cookie exactly once inside `DatabaseSecurityContextRepository` before reaching `:api`, eliminating `AdminAuthRepository` session-lookup coupling from `DefaultProfileService` and `DefaultPronounPresetService`.
- **Assumptions**: Pre-release `0.1.0` permits requiring `XSRF-TOKEN` / `X-XSRF-TOKEN` on mutating endpoints (`POST /api/auth/logout`, `POST /api/v1/users/{user}:completeOnboarding`, `PATCH /api/v1/users/{user}/profile`) and adding `V4__add_user_session_factors.sql` without backfilling ephemeral dev sessions.
- **Open Questions**: In-force `ADR-0010` must be superseded by a new MADR-full decision record (`ADR-0015`) during the `adr` phase (see **Open Questions** below).

## Goals / Non-Goals

**Goals:**
- Supersede `ADR-0010` with an explicit Spring Security 7 `SecurityFilterChain` in `:server` (`proxyBeanMethods = false`, container `HttpSession` disabled) that owns `/api/auth/*` protocol ceremonies natively and prepares zero-rework extension slots for `http.webAuthn(...)` (Passkeys) and `http.oneTimeTokenLogin(...)` (Magic Links).
- Persist Spring Security 7 `FactorGrantedAuthority` grants and `issued_at` timestamps across requests via Flyway `V4__add_user_session_factors.sql` and `DatabaseSecurityContextRepository` while storing only SHA-256 token digests at rest in `tayt_admin`.
- Enable Spring Security 7's native `http.csrf(csrf -> csrf.spa())` (`XSRF-TOKEN` cookie + `X-XSRF-TOKEN` request header) paired with `Origin` / `Sec-Fetch-Site` defense-in-depth across mutating endpoints and `:frontend` fetch clients.
- Permit focused `org.springframework.security..` dependencies in `:api` alongside `:server` (keeping `:common`, `:database`, and `:migration` Spring-Security-free) so `:api` controllers and service ports accept a typed `TaytAuthenticatedPrincipal` via `@AuthenticationPrincipal` instead of `@Nullable String rawSessionToken`.
- Preserve 100% OpenAPI `3.1` spec-first coverage, `X-Trace-Id` **Correlation ID** headers, defense-in-depth response headers, split two-phase lock-free OIDC callback transactions, optional-at-boot Google credentials (`503` fail-closed), and bidirectional route-parity verification across `:api` and `:server`.

**Non-Goals:**
- Implementing WebAuthn Passkeys (`spring-security-webauthn` / `http.webAuthn(...)`) or One-Time Token Magic Links (`http.oneTimeTokenLogin(...)` + outbound email delivery) in this change; both are intentionally deferred to dedicated follow-up **Steel Wire** changes built on this foundation.
- Introducing `HttpSession` or `spring-session-jdbc` (`SPRING_SESSION` / serialized `bytea` attribute blobs).
- Persisting upstream Google OAuth `access_token` or `refresh_token` credentials.
- Changing any HAProxy (`docker/haproxy/haproxy.cfg`) or Caddy (`docker/frontend/Caddyfile`) configuration.

## Decisions

### 1. Explicit `SecurityFilterChain` Owning `/api/auth/*` Ceremonies + Split OpenAPI Route-Parity Verification

**Choice**: Configure a single explicit `@Configuration(proxyBeanMethods = false)` security configuration in `:server` building a `SecurityFilterChain` with:
- `sessionManagement` / request-cache / form-login / HTTP Basic disabled (no `HttpSession` creation; `NullRequestCache` so unauthenticated API calls never create saved-request cookies or HTML login redirects).
- `oauth2Login` remapped to `authorizationEndpoint(a -> a.baseUri("/api/auth/login"))` (`GET /api/auth/login/google`) and `redirectionEndpoint(r -> r.baseUri("/api/auth/callback/*"))` (`GET /api/auth/callback/google`), with `authorizedClientService` / `authorizedClientRepository` wired to a deliberate no-op adapter that discards upstream OAuth2 access and refresh tokens immediately after authentication.
- `logout` remapped to `logoutUrl("/api/auth/logout")` (`POST /api/auth/logout`) executing a database session revocation `LogoutHandler`, cookie-clearing handler, CSRF logout handler, and `204 No Content` success handler.
- `authorizeHttpRequests` permitting `GET`/`HEAD` on `:8081` `/actuator/health/**` (`EndpointRequest.to(HealthEndpoint.class)`), `GET /healthz`, `GET /api/auth/session`, and ceremony endpoints, requiring `authenticated()` on `/api/v1/**`, and ending with `anyRequest().denyAll()` fail-closed.
- Split route-parity guards: `:api` declares an immutable `AuthCeremonyRoutes` descriptor listing filter-owned `(method, path)` operations in `openapi.json`; `:api`'s `OpenApiRouteParityTest` verifies `mvcRoutes == (openApiRoutes - AuthCeremonyRoutes.ALL)`, while `:server`'s `ServerOpenApiRouteParityTest` verifies `(mvcRoutes ∪ activeFilterCeremonyRoutes) == openApiRoutes` and `mvcRoutes ∩ activeFilterCeremonyRoutes == ∅`.

**Alternatives considered**:
- *Keep `@RestController` wrappers in `:api` for every `/api/auth/*` route and invoke lower-level Spring Security components manually*: Preserves a single MVC-only parity test, but forfeits `http.oauth2Login()`, `http.logout()`, `http.webAuthn()`, and `http.oneTimeTokenLogin()` filter integration, recreating custom ceremony orchestration.
- *Remove `/api/auth/*` ceremony routes from `openapi.json`*: Loses OpenAPI wire validation (`OpenApiContractValidator`) on OAuth redirects, logouts, and `ProblemDetail` errors, and removes generated TypeScript types for `:frontend`.

### 2. Permit Focused `org.springframework.security..` in `:api` with `TaytAuthenticatedPrincipal`

**Choice**: Add BOM-managed `spring-security-core` in main scope (plus `spring-security-web`, `spring-security-test`, and `spring-boot-starter-security-test` in test scope) to `:api`, update `ArchitectureIntegrationTest#securityLibraries_nonServerAndApiModules_areForbidden` so `org.springframework.security..` remains forbidden in `:common`, `:database`, and `:migration`, and define:
- `public record TaytAuthenticatedPrincipal(UserId userId, PublicUserId publicId) implements AuthenticatedPrincipal` in `org.larpconnect.tayt.api.auth` (`getName()` returning `publicId.value().toString()`, never exposing internal UUIDv7 `userId` externally).
- `AuthController` narrowed solely to `GET /api/auth/session`, accepting `@AuthenticationPrincipal @Nullable TaytAuthenticatedPrincipal principal` and delegating to `AuthSessionService`.
- `ProfileController` and `PronounPresetController` accepting non-null `@AuthenticationPrincipal TaytAuthenticatedPrincipal principal` and passing `principal` directly to `ProfileService` and `PronounPresetService` (eliminating `@Nullable String rawSessionToken` parameters and removing `AdminAuthRepository` session dependencies from `DefaultProfileService` and `DefaultPronounPresetService`).

**Alternatives considered**:
- *Keep `:api` Spring-Security-free via a custom `HandlerMethodArgumentResolver` in `:server`*: Preserves the old ArchUnit list, but prevents `:api` from using standard `@AuthenticationPrincipal` and `spring-security-test` MockMvc post-processors (`csrf()`, `authentication(...)`) in `:api` slice tests.

### 3. `V4` `tayt_admin.user_session_factors` and `DatabaseSecurityContextRepository` (Zero `HttpSession`)

**Choice**: Keep container `HttpSession` completely disabled and implement Spring Security's `SecurityContextRepository` (`DatabaseSecurityContextRepository` in `:server`) backed by `@AdminDatabase` tables in `:database`:
- Add `migration/src/main/resources/db/migration/V4__add_user_session_factors.sql` creating:
  ```sql
  CREATE TABLE tayt_admin.user_session_factors (
      token_hash BYTEA NOT NULL
          REFERENCES tayt_admin.user_sessions (token_hash) ON DELETE CASCADE,
      factor TEXT NOT NULL,
      issued_at TIMESTAMPTZ NOT NULL,
      PRIMARY KEY (token_hash, factor),
      CONSTRAINT user_session_factors_token_hash_len_check
          CHECK (octet_length(token_hash) = 32),
      CONSTRAINT user_session_factors_factor_trimmed_check
          CHECK (factor = btrim(factor) AND length(factor) > 0 AND length(factor) <= 100)
  );
  ```
  with zero grants to `tayt_user` (inheriting `V1` fail-closed `tayt_admin` defaults).
- Extend `:database` (`AdminAuthRepository`, remaining free of `org.springframework.security..`) with pure domain value records (`SessionFactorGrant(String factor, Instant issuedAt)` and an enriched active-session projection joining `tayt_admin.user_sessions`, `tayt_user.users (id, public_id)`, and `tayt_admin.user_session_factors`).
- On OIDC authentication success, explicitly stamp `FactorGrantedAuthority.fromAuthority(FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY, issuedAt)` alongside `ROLE_USER` (guarding against upstream `OidcAuthorizationCodeAuthenticationProvider` omitting the factor stamp in `spring-security#19140`) and atomically persist the user/identity, `tayt_admin.user_sessions` (`SHA-256(rawSessionToken)`), and `tayt_admin.user_session_factors` in **TX 2**.
- On subsequent requests (`loadDeferredContext`), `DatabaseSecurityContextRepository` hashes `tayt_session`, loads `TaytAuthenticatedPrincipal` + `FactorGrantedAuthority` instances (reconstructed with their stored `issued_at` timestamps), and marks requests carrying an unknown/expired `tayt_session` cookie so `GET /api/auth/session` and `401` `AuthenticationEntryPoint` responses emit `Set-Cookie: tayt_session=; Max-Age=0` to clear stale browser cookies.
- Because `DatabaseSecurityContextRepository` looks up `tayt_session` on `@AdminDatabase` (`5`-connection HikariCP pool), apply a dedicated bulkhead semaphore / concurrency guard around `@AdminDatabase` session resolution (replacing the per-service `DefaultProfileService` / `DefaultPronounPresetService` session-lookup bulkheads cleanly) so bursty authenticated requests fail closed with `503 application/problem+json` rather than exhausting `adminDataSource`.

**Alternatives considered**:
- *Adopt `spring-session-jdbc`*: Stores raw session IDs and serialized Java/JSON attribute blobs in `SPRING_SESSION*`, creates anonymous DB session rows during unauthenticated login/passkey challenges, and abandons `ADR-0009`'s 3NF–5NF hashed-token schema.
- *Defer `tayt_admin.user_session_factors`*: Makes `SecurityContextRepository` lossy across requests for `FactorGrantedAuthority#getIssuedAt()`, forcing another session repository redesign as soon as Passkeys (`FACTOR_WEBAUTHN`), Magic Links (`FACTOR_OTT`), or time-based step-up rules arrive.

### 4. Preserve Split Two-Phase Lock-Free OIDC Transactions & Optional-at-Boot Fail-Closed `503` Behavior Inside `oauth2Login`

**Choice**: Do **not** bind `spring.security.oauth2.client.registration.google.*` in `application.properties` (which fails boot when credentials are omitted or performs eager startup network discovery). Instead, wire explicit OAuth2 client components into `http.oauth2Login(...)` in `:server`:
- **Optional-at-Boot & Discovery Gate**: An explicit pre-ceremony filter / `OAuth2AuthorizationRequestResolver` checks `GoogleOidcSettings#isConfigured()`, enforces the `tayt.auth.login.max-concurrency` (`3`) bulkhead on `GET /api/auth/login/google`, resolves the immutable `google` row from `tayt_admin.oauth_providers` (cached in bounded `Caffeine`), and fetches OIDC Discovery metadata via `OidcDiscoveryClient` (bounded `Caffeine` cache enforcing `https://` endpoints whenever the issuer URI uses `https://`). Unconfigured credentials, `issuer_uri` mismatches, concurrency rejections, or discovery outages immediately write OpenAPI-valid HTTP `503 application/problem+json` without throwing unhandled startup errors.
- **TX 1 (`DatabaseAuthorizationRequestRepository`)**: `saveAuthorizationRequest` persists `state_hash`, `browser_binding_hash` (`SHA-256(tayt_oauth_state)`), `provider_id`, `nonce`, `pkce_code_verifier`, `redirect_uri`, and `expires_at` in `tayt_admin.oauth_authorization_requests` and emits `tayt_oauth_state`. `removeAuthorizationRequest` commits `DELETE ... RETURNING` matching both `state_hash` and `browser_binding_hash` **before** Spring Security's `OAuth2LoginAuthenticationFilter` invokes `AuthenticationManager`, recording handshake consumption on the request so `tayt_oauth_state` is expired (`Max-Age=0`) if and only if an initiating handshake was consumed.
- **Lock-Free Token Exchange & ID-Token Verification**: `RestClientAuthorizationCodeTokenResponseClient` (backed by a timeout-bounded, non-trace-propagating `RestClient`) exchanges the code + PKCE `code_verifier`, and `OidcAuthorizationCodeAuthenticationProvider` verifies the ID Token using a bounded `Caffeine`-cached `NimbusJwtDecoder` (`RS256` signature, `iss`, `aud`, multi-audience `azp` matching `client_id`, `exp`, `nonce`) and `email_verified == true` inside a custom `OidcUserService`—all with zero JDBC connection held open.
- **TX 2 & RFC 9457 Failure Handler**: Provisioning/resolving the **User** and issuing the hashed `tayt_session` + `FACTOR_AUTHORIZATION_CODE` rows runs in one `@AdminDatabase` transaction. Custom `OAuth2Error` codes classify email collisions (`409 Conflict`), upstream OIDC `5xx`/network outages (`503 Service Unavailable`), malformed callback parameters or upstream `error` query params (`400 Bad Request`), and invalid/replayed state, binding cookie, or JWT claims (`401 Unauthorized`), rendered as OpenAPI-valid `application/problem+json` by `TaytOAuth2AuthenticationFailureHandler`.

**Alternatives considered**:
- *Standard `spring.security.oauth2.client.provider.google.issuer-uri` property auto-configuration*: Performs network discovery during `ApplicationContext` startup (breaking offline/credential-free `docker compose up` and unit tests) and defaults to `302 /login?error` HTML redirects on failure instead of `400`/`401`/`409`/`503` `ProblemDetail` JSON.

### 5. Spring Security 7 `http.csrf(csrf -> csrf.spa())` + Fetch-Metadata Origin Defense-in-Depth + Unified Filter Ordering

**Choice**:
- Configure `http.csrf(csrf -> csrf.spa())` customizing the underlying `CookieCsrfTokenRepository` so `XSRF-TOKEN` uses `HttpOnly = false`, `Path = "/"`, `SameSite = "Lax"`, and `Secure = true` whenever `authHttpSettings.publicBaseUrl()` uses `https://` (`XorCsrfTokenRequestAttributeHandler` + eager cookie emission on safe `GET` requests when absent or rotated).
- Keep `SameOriginRequestValidator` active inside the `SecurityFilterChain` (rejecting non-`same-origin` `Sec-Fetch-Site`, mismatched `Origin`, or duplicate headers with `403 application/problem+json`) as defense-in-depth alongside `CsrfFilter`, while narrowing `:api`'s `ApiBodyGuardFilter` to enforce `Content-Type: application/json` (`415`) and the `32_768`-byte request stream limit (`413`) on mutating `/api/v1/**` requests after security checks pass.
- Ensure response headers (`Cache-Control: no-store`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'`, `Permissions-Policy`) and `ApiTraceIdFilter` (`X-Trace-Id` from SLF4J MDC) wrap the entire `SecurityFilterChain` (never double-registering filters as both chain filters and auto-registered Servlet `@Bean`s) so every `302`, `204`, `200`, and `4xx`/`5xx` `ProblemDetail` response carries full headers and trace correlation.
- Update `frontend/src/api/` with a shared `csrfToken.ts` helper reading `XSRF-TOKEN` from `document.cookie` (`decodeURIComponent`) and attaching `X-XSRF-TOKEN` on `POST /api/auth/logout`, `POST /api/v1/users/me:completeOnboarding`, and `PATCH /api/v1/users/me/profile`.

**Alternatives considered**:
- *Disable `CsrfFilter` and rely only on `Origin` / `Sec-Fetch-Site`*: Leaves non-browser/missing-`Origin` handling inconsistent and fights Spring Security's built-in `POST` ceremony filters for upcoming Passkeys (`webAuthn()`) and Magic Links (`oneTimeTokenLogin()`).

## Risks / Trade-offs

- **[Risk] Spring Security protects `:8081` Actuator probes by default, causing HAProxy liveness checks to fail with `401`** -> **Mitigation**: Explicitly permit `GET`/`HEAD` on `EndpointRequest.to(HealthEndpoint.class)` (port `:8081` `/actuator/health/**`) in `SecurityFilterChain` and verify anonymous `200`/`503` responses on `:8081` in `:server` tests and `:integration` Cucumber scenarios.
- **[Risk] `CsrfAuthenticationStrategy` / `CsrfLogoutHandler` rotates or clears `XSRF-TOKEN` on login and logout, causing subsequent SPA mutations to `403` if no new token is loaded** -> **Mitigation**: `csrf.spa()` enables eager deferred token loading on every safe `GET`; after OIDC `302 /` redirect and after `POST /api/auth/logout`, `:frontend` already calls `GET /api/auth/session` (or renders signed-out view), receiving a fresh `XSRF-TOKEN` cookie before any next mutation. Verify full login -> onboarding `POST` -> workspace `PATCH` -> logout `POST` -> re-login loop in headless Chromium.
- **[Risk] Custom filters added to `SecurityFilterChain` and also exposed as Spring `@Bean`s get auto-registered twice by Spring Boot's Servlet container** -> **Mitigation**: Construct security-chain-internal filters via pure factories inside `TaytSecurityConfiguration` (not top-level `@Bean`s) or disable standalone Servlet registration via `FilterRegistrationBean#setEnabled(false)`, keeping `ApiTraceIdFilter` at outer Servlet precedence so `X-Trace-Id` wraps all filter-chain exits.
- **[Risk] Filter-owned `/api/auth/*` endpoints drift from `openapi.json` once removed from Spring MVC `RequestMappingHandlerMapping`** -> **Mitigation**: Enforce split route parity (`OpenApiRouteParityTest` in `:api` + `ServerOpenApiRouteParityTest` in `:server`) plus wire-level `OpenApiContractValidator` assertions across every `/api/auth/*` status branch in `:server` and `:integration`.
- **[Risk] `OidcAuthorizationCodeAuthenticationProvider` in Spring Security 7.0/7.1 omits `FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY` (`spring-security#19140`)** -> **Mitigation**: Explicitly stamp `FactorGrantedAuthority.fromAuthority(FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY, issuedAt)` when constructing the authenticated session principal and assert its presence both in `SecurityContext` and in `tayt_admin.user_session_factors`.

## Migration Plan

1. **Pre-Launch Flyway `V4` Execution**: During container startup (`docker/server/entrypoint.sh`), `:migration` applies `V4__add_user_session_factors.sql` as role `tayt` before scrubbing `TAYT_DATABASE_MIGRATION_*` credentials and `exec`-ing `:server`. Existing pre-release `tayt_admin.user_sessions` rows (if any in local dev volumes) either remain valid with zero extra factor rows or can re-authenticate cleanly.
2. **Coordinated SPA + Server Rollout**: Because `compose.yaml` and production deployments update `:server` and `:frontend` together, `:server` begins issuing `XSRF-TOKEN` cookies on `GET /api/auth/session` while `:frontend` begins echoing `X-XSRF-TOKEN` on mutating `POST` and `PATCH` requests. No HAProxy or Caddy config changes are required.
3. **Rollback Strategy**: Pre-1.0 rollback reverts `:server` and `:frontend` images together; `tayt_admin.user_session_factors` is an additive child table (`ON DELETE CASCADE` from `tayt_admin.user_sessions`) that does not alter existing `V1..V3` columns or constraints.

## Open Questions

- **ADR Supersession Required (`ADR-0010`)**: In-force `adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md` explicitly rejected `spring-boot-starter-security-oauth2-client` / `SecurityFilterChain` and forbade `org.springframework.security..` in `:api`. During the `adr` step, `ADR-0010` must remain byte-identical while a new MADR-full record (`adr/0015-...md`) is drafted and confirmed to supersede `ADR-0010` (recording the Spring Security 7 `SecurityFilterChain`, `tayt_admin` storage SPIs + `user_session_factors`, `csrf.spa()`, `:api` `@AuthenticationPrincipal` allowance, and split OpenAPI route-parity guard).

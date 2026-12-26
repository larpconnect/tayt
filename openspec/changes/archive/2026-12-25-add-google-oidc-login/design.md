## Context

**Tayt** (**Skein**) currently runs a ten-module Gradle `9.9.4` and Java 25 LTS **Walking Skeleton** (`:parent`, `:bom`, `:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:frontend`, `:integration`) deployed as four containers (`haproxy` **Front Door Proxy**, Caddy `frontend` **Static Web Tier**, `server` executing pre-launch Flyway `:migration` before Spring Boot `4.2.1` `:server`, and PostgreSQL `19.0` + PostGIS `3.7` `database`). Today, the system exposes only `GET /healthz`, static shell assets, and `SELECT 1` probes across dual runtime JDBC pools (`@Primary` `tayt_user` and `@AdminDatabase` `tayt_admin`), with zero application tables and no concept of an authenticated **User**.

Prior in-force repository ADRs reviewed before authoring this design (all eight `accepted`, none superseded):
- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`): Enforces Spotless, Checkstyle (`500` file SLOC, `50` method SLOC, `10` cyclomatic complexity, `200` NPath complexity, `maxWarnings = 0`), ErrorProne + NullAway (**Null-Marked** JSpecify mode), SpotBugs (`Effort.MAX`), and JaCoCo (`85%` line / `90%` branch) across all Java modules.
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`): Centralizes all external coordinates in `gradle/libs.versions.toml` (**Version Catalog**) and constrains versions through `:parent` and `:bom` **Java Platforms**.
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`): Requires each Spring-aware library module (`:api`, `:database`) to expose at most one root `@Configuration(proxyBeanMethods = false)` **Module Configuration** with zero `@ComponentScan` and zero sibling `@Import`, assembled exclusively at `:server` (**Module Composition Root**) with `:api` and `:database` kept mutually independent.
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`): Requires every Spring MVC route in `:api` to match `api/src/main/resources/openapi/openapi.json` one-to-one (`OpenApiRouteParityTest`) and conform to closed JSON Schema `2020-12` contracts (`additionalProperties: false`).
- `adr/0005-standalone-spring-free-flyway-migration-cli.md` (`accepted`): Executes versioned SQL migrations from `migration/src/main/resources/db/migration/` as database-owner role `tayt` prior to scrubbing `TAYT_DATABASE_MIGRATION_*` variables and `exec`-ing `:server`.
- `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` (`accepted`): Isolates `tayt` (DDL owner of schemas `tayt`, `tayt_admin`, `tayt_user`), `tayt_admin` (`@AdminDatabase` pool; default DML on `tayt_admin` and `tayt_user`; `search_path = tayt_admin, public`; `NOBYPASSRLS`), and `tayt_user` (`@Primary` pool; default DML on `tayt_user` only; `USAGE`-only on `tayt_admin`; `search_path = tayt_user, public`; `NOBYPASSRLS`). Notably, `ADR-0006` explicitly anticipated layering Row-Level Security policies onto `tayt_user` without granting `BYPASSRLS` to any application role, so `ADR-0006` remains in force without supersession.
- `adr/0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md` (`accepted`) and `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md` (`accepted`): Govern `:frontend`'s OpenAPI TypeScript contract generation (`openapi-schema.d.ts`), Vitest `85%` / `90%` coverage gates, read-only Caddy **Static Web Tier** (`default-src 'self'` CSP, strict `404` on unknown static paths), HAProxy split routing (`/healthz`, `/api`, `/api/*` -> `server:8080`; all else -> `frontend:8080`), and Testcontainers headless Chromium verification in `:integration`.

### C4 Architecture Views (Strict C4 Notation)

#### Level 2 — C4 Container Diagram (`Tayt` Google OIDC Authentication and 3NF–5NF RLS Slice)

```mermaid
flowchart TB
  visitor["Visitor or Authenticated User
[Person]
Accesses Skein at / in a web browser to sign in with Google and view their workspace"]

  googleOidc["Google OIDC Provider
[External System: accounts.google.com]
Authenticates Google accounts, serves OIDC Discovery & JWKS keys, and issues RS256 ID Tokens"]

  cucumberRunner["Cucumber + Testcontainers Runner (:integration)
[External Test System: JUnit 6 / Cucumber 8.1 / Testcontainers 2.0]
Provisions Ephemeral Credentials, drives Chromium & HTTP assertions, and verifies RLS/ACLs"]

  oidcStub["Hermetic OIDC Provider Stub
[External Test Container on tayt-internal]
Serves /.well-known/openid-configuration, /authorize, /token, and ephemeral RS256 /jwks in :integration"]

  chromiumBrowser["Headless Chromium Browser
[External Test Container: selenium/standalone-chromium]
Executes click-to-login, cookie session persistence, and sign-out against http://haproxy:8080/"]

  subgraph taytSystem["Tayt [Software System]"]
    haproxy["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Published on :8080; denies /actuator/* (403), routes /healthz & /api/* (including /api/auth/*) to server while preserving backend 503 application/problem+json, and routes / & static assets to frontend"]

    frontendStatic["Static Web Tier (frontend)
[Container: Caddy 2.11 Alpine, non-root & read-only]
Serves compiled SolidJS App (signed-out welcome view & signed-in workspace view) with strict self-only CSP"]

    serverContainer["Tayt Application Container (server)
[Container: Java 25 LTS Runtime Image]
Runs pre-launch :migration (V1 + V2 DDL), scrubs migration env, and execs Spring Boot 4.2.1 :server exposing /healthz and /api/auth/*"]

    database["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 + PostGIS 3.7]
Hosts tayt_admin (oauth_*, user_sessions) and RLS-protected tayt_user (users, user_profiles, user_emails*)"]
  end

  visitor -->|"Loads /, clicks Sign in (/api/auth/login/google), & calls /api/auth/session [HTTP(S), JSON & Cookies]"| haproxy
  visitor <-->|"302 Authorization redirect & callback code [HTTPS OAuth2 / OIDC]"| googleOidc
  haproxy -->|"Forwards /, /assets/*, /manifest.webmanifest, /.well-known/security.txt [HTTP :8080]"| frontendStatic
  haproxy -->|"Forwards /healthz and /api/auth/* [HTTP :8080]"| serverContainer
  serverContainer -->|"Fetches OIDC Discovery/JWKS & exchanges code + PKCE verifier [HTTPS, JSON/JWT]"| googleOidc
  serverContainer -->|"V1+V2 DDL (tayt), auth/session TXs (tayt_admin), & RLS reads (tayt_user) [JDBC :5432]"| database
  cucumberRunner -->|"Drives browser sign-in & sign-out [W3C WebDriver]"| chromiumBrowser
  chromiumBrowser -->|"Navigates http://haproxy:8080/ & follows 302 OIDC redirects [HTTP]"| haproxy
  chromiumBrowser <-->|"Follows internal OIDC /authorize redirect [HTTP on tayt-internal]"| oidcStub
  serverContainer -.->|"Overrides issuer via TAYT_AUTH_GOOGLE_ISSUER_URI during :integration [HTTP]"| oidcStub
```

#### Level 3 — C4 Component Diagram (`:api`, `:server`, and `:database` Authentication Seam)

```mermaid
flowchart TB
  haproxyEdge["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]"]

  oidcIssuer["OIDC Provider (Google or Hermetic Test Stub)
[External OIDC / JWKS Endpoint]"]

  pgDb["PostgreSQL 19 Database
[Container: Schemas tayt_admin & tayt_user]"]

  subgraph serverJvm["Runtime Server Process (:server — Spring Boot 4.2.1 on Java 25 Virtual Threads)"]
    subgraph apiModule[":api Module (org.larpconnect.tayt.api)"]
      authController["AuthController
[Component: Spring MVC @RestController]
Exposes GET /api/auth/session, GET /api/auth/login/google, GET /api/auth/callback/google, POST /api/auth/logout; enforces Origin/Sec-Fetch-Site & emits HttpOnly tayt_session and tayt_oauth_state cookies"]

      authPort["AuthService & AuthDtos
[Component: Port Interface + Java 25 Records]
Decouples :api HTTP layer from :server OIDC crypto and :database JDBC"]
    end

    subgraph serverModule[":server Module (org.larpconnect.tayt.server)"]
      oidcOrchestrator["DefaultAuthService
[Component: IOSP-Lite Auth Orchestrator]
Coordinates split TX 1 (state + browser_binding_hash consume), outbound OIDC exchange/verify, TX 2 (3NF-5NF upsert + session), session lookup, and logout"]

      oidcClient["GoogleOidcClient & IdTokenVerifier
[Component: RestClient + Caffeine + NimbusJwtDecoder]
Caches discovery & decoders via Caffeine, enforces HTTPS endpoints for https:// issuers, exchanges code + PKCE verifier, validates RS256 JWKS signature, iss, aud, azp, exp, nonce, and email_verified=true, maps upstream outages to 503, and discards tokens"]
    end

    subgraph dbModule[":database Module (org.larpconnect.tayt.database)"]
      txRunners["AdminTransactionRunner & UserRlsTransactionRunner
[Component: Dual TransactionTemplate Runners]
Binds @AdminDatabase TXs to adminDataSource and @Primary TXs to userDataSource with transaction-local set_config('tayt.current_user_id', id, true)"]

      adminAuthRepo["AdminAuthRepository & SessionRepository
[Component: @AdminDatabase JdbcClient Adapters]
Schema-qualified SQL on tayt_admin.{oauth_*, user_sessions} and atomic first-login inserts into tayt_user.*"]

      userAccountRepo["UserAccountRepository
[Component: @Primary JdbcClient Adapter]
Reads tayt_user.{users, user_profiles, user_primary_emails, user_emails} under active PostgreSQL RLS"]
    end
  end

  haproxyEdge -->|"HTTP /api/auth/*"| authController
  authController -->|"Delegates via port"| authPort
  oidcOrchestrator -.->|"Implements"| authPort
  oidcOrchestrator -->|"Exchanges code & verifies ID Token"| oidcClient
  oidcClient -->|"HTTPS OIDC Discovery, Token, JWKS"| oidcIssuer
  oidcOrchestrator -->|"Admin auth & session TXs"| adminAuthRepo
  oidcOrchestrator -->|"Userland RLS profile/email read"| userAccountRepo
  adminAuthRepo -->|"Executes inside admin TX"| txRunners
  userAccountRepo -->|"Executes inside RLS user TX"| txRunners
  txRunners -->|"Dual HikariCP lazy pools [JDBC :5432]"| pgDb
```

#### Dynamic View — First-Time Google Registration and Subsequent RLS Session Inspection

```mermaid
sequenceDiagram
  actor Visitor
  participant Browser as SolidJS App (/)
  participant Edge as HAProxy -> :server (/api/auth/*)
  participant AdminDB as PostgreSQL (@AdminDatabase tayt_admin)
  participant OIDC as Google OIDC Provider
  participant UserDB as PostgreSQL (@Primary tayt_user + RLS)

  Visitor->>Browser: Open /
  Browser->>Edge: GET /api/auth/session
  Edge-->>Browser: 200 {"authenticated": false, "googleLoginEnabled": true}
  Browser-->>Visitor: Render Signed-Out Welcome View ("Sign in with Google")

  Visitor->>Edge: Click <a href="/api/auth/login/google">
  Edge->>AdminDB: INSERT tayt_admin.oauth_authorization_requests (state_hash, browser_binding_hash, nonce, pkce_code_verifier, expires_at)
  Edge-->>Visitor: 302 Redirect -> Google /authorize (state, nonce, code_challenge S256) + Set-Cookie: tayt_oauth_state=<raw>; HttpOnly; SameSite=Lax; Path=/api/auth/callback/google

  Visitor->>OIDC: Authenticate with Google
  OIDC-->>Visitor: 302 Redirect -> /api/auth/callback/google?code=...&state=...
  Visitor->>Edge: GET /api/auth/callback/google?code=...&state=... (Cookie: tayt_oauth_state=<raw>)

  Edge->>AdminDB: TX 1: DELETE ... WHERE state_hash=? AND browser_binding_hash=? AND expires_at > now() RETURNING nonce, pkce_code_verifier
  AdminDB-->>Edge: Commit TX 1 (connection released before outbound HTTP)

  Edge->>OIDC: POST /token (code + pkce_code_verifier) & GET /jwks
  OIDC-->>Edge: ID Token + access_token (verify sig, iss, aud, azp, exp, nonce, email_verified=true; discard access/refresh tokens)

  Edge->>AdminDB: TX 2: Provision tayt_user.{users, user_profiles, user_emails, user_email_verifications, user_primary_emails} + tayt_admin.{oauth_identities, user_sessions}
  AdminDB-->>Edge: Commit TX 2
  Edge-->>Visitor: 302 Redirect -> / (Set-Cookie: tayt_session=<raw>; HttpOnly; SameSite=Lax; Path=/ & expire tayt_oauth_state)

  Visitor->>Browser: Load /
  Browser->>Edge: GET /api/auth/session (Cookie: tayt_session=<raw>)
  Edge->>AdminDB: Lookup user_id by token_hash in tayt_admin.user_sessions (expires_at > now())
  Edge->>UserDB: RLS TX: set_config('tayt.current_user_id', user_id, true) + SELECT display_name, primary email
  UserDB-->>Edge: Authenticated User snapshot
  Edge-->>Browser: 200 {"authenticated": true, "googleLoginEnabled": true, "user": {...}}
  Browser-->>Visitor: Render Signed-In Workspace View (displayName, primaryEmail, "Sign out")
```

**Diagram Boundaries, Responsibilities, Assumptions, and Open Questions:**
- **Minimal edge proxy refinement and zero CSP changes**: Because all four authentication routes live under `/api/auth/*` and no external Google avatar URLs are rendered, `docker/frontend/Caddyfile` (`default-src 'self'; img-src 'self'; connect-src 'self'`) and HAProxy path ACLs (`/api/*` -> `tayt_backend`) remain unchanged; `docker/haproxy/haproxy.cfg` only narrows its `http-after-response set-status 500` rule to exclude `application/problem+json` responses so intentional backend `:server` HTTP `503` ProblemDetails on `/api/auth/*` pass through unmodified while gateway `502`/`503`/`504` failures still normalize to `500 {"status":"DOWN"}`.
- **Sibling module independence preserved**: `:api` defines HTTP controllers, DTOs, and the `AuthService` port interface without depending on `:database` or `org.springframework.security..`; `:database` implements dual transaction runners and JDBC repositories without depending on `:api` or `org.springframework.security..`; `:server` bridges `:api`, `:database`, `spring-security-oauth2-jose`, and `caffeine`.
- **Assumptions**: Google is the sole OIDC provider configured for this slice (`scope=openid email profile`), upstream OIDC emails must report `email_verified = true` to register or link an account, Login CSRF is mitigated by binding each `oauth_authorization_requests` row to an `HttpOnly; SameSite=Lax; Path=/api/auth/callback/google` `tayt_oauth_state` cookie via `browser_binding_hash`, and browser sessions use server-side opaque tokens hashed with SHA-256 in PostgreSQL rather than stateless client-held JWT cookies so logout revocation is immediate.
- **Open questions**: None unresolved; the three durable architectural commitments introduced here (`ADR-0009` 3NF–5NF dual-schema identity/auth partitioning with PostgreSQL RLS, `ADR-0010` Thin-Spring `/api/auth/*` BFF OIDC orchestration with hashed database sessions, and `ADR-0011` UUIDv7/UUIDv4 identifier strategy) are recorded in `adr/`.

## Goals / Non-Goals

**Goals:**
- Deliver `V2__create_identity_and_oauth_tables.sql` in `:migration` implementing a strict 3NF–5NF `NOT NULL` relational model across `tayt_user` (5 identity/email/**Profile** tables with `ENABLE` and `FORCE ROW LEVEL SECURITY`) and `tayt_admin` (4 OIDC/handshake/session tables inaccessible to `tayt_user`).
- Wire dedicated `@AdminDatabase` and `@Primary` RLS `TransactionTemplate` runners in `:database`, ensuring atomic multi-table **User** registration and transaction-local `tayt.current_user_id` scoping without HikariCP connection-state leakage.
- Expose OpenAPI `3.1`-governed `GET /api/auth/session`, `GET /api/auth/login/google`, `GET /api/auth/callback/google`, and `POST /api/auth/logout` endpoints in `:api` and orchestrate Google OIDC PKCE (`S256`) + `nonce` + JWKS ID-token verification in `:server` using `RestClient` and `spring-security-oauth2-jose` (`NimbusJwtDecoder`) without holding database connections across remote HTTP calls.
- Update `:frontend` to render clearly distinct signed-out welcome and signed-in workspace views synchronized with `openapi.json` while preserving `<header>`, `<main>`, and degraded `/healthz` (`DOWN`) behavior.
- Verify the complete browser click-to-login, 3NF–5NF registration, PostgreSQL RLS/ACL isolation, and sign-out workflow hermetically in `:integration` using Testcontainers headless Chromium and an in-network RS256 OIDC provider stub.

**Non-Goals:**
- Creating a global `individuals` table for unauthenticated people (non-account walk-in **Participants** remain local to future **Studio** event tables until claimed by a **User**).
- Persisting upstream Google OAuth2 `access_token` or `refresh_token` credentials (Tayt uses Google strictly for OIDC authentication in this slice and discards provider tokens immediately after verifying the ID Token).
- Adding secondary OAuth providers (Discord, GitHub, Apple), magic-link email delivery, or multi-account UI linking management screens.
- Introducing Hibernate ORM / JPA, Spring Session JDBC tables, or `spring-boot-starter-security-oauth2-client` Servlet filter chains.

## Decisions

### 1. Nine-Table 3NF–5NF Identity and OIDC Decomposition Partitioned Across `tayt_user` and `tayt_admin` with Forced RLS
- **Choice**: Author `migration/src/main/resources/db/migration/V2__create_identity_and_oauth_tables.sql` (owned and executed by role `tayt`) creating nine `NOT NULL` tables with explicit schema qualification, zero sequential columns (`SERIAL`, `BIGSERIAL`, or `GENERATED ... AS IDENTITY`), **UUIDv7** primary keys across all internal and non-privacy-sensitive entity IDs (`CHECK (uuid_extract_version(...) = 7)`), and a dedicated external **UUIDv4** `public_id` (`CHECK (uuid_extract_version(public_id) = 4)`) on `tayt_user.users` (mirroring the rule that future `studios` will also expose only a **UUIDv4** `public_id` externally so creation timestamps cannot be inferred):

| Schema & Table | Primary Key | Key Columns & Constraints (`NOT NULL` throughout) | Normal Form & Security Role |
| --- | --- | --- | --- |
| `tayt_user.users` | `id UUID` (`v7`) | `public_id UUID UNIQUE` (`v4`), `created_at TIMESTAMPTZ`, `CHECK (uuid_extract_version(id) = 7)`, `CHECK (uuid_extract_version(public_id) = 4)` | Pure global **User** account anchor; internal `id` (`UUIDv7`) for B-tree/FK/RLS joins, external `public_id` (`UUIDv4`) for `/api/*`, zero provider or mutable columns (`5NF`). |
| `tayt_user.user_profiles` | `user_id UUID` | `FK -> tayt_user.users(id) ON DELETE CASCADE`, `display_name TEXT` (non-blank `CHECK`), `updated_at TIMESTAMPTZ` | Portable **User** **Profile** projection isolated from auth credentials (`3NF`/`5NF`). |
| `tayt_user.user_emails` | `id UUID` (`v7`) | `user_id UUID FK -> tayt_user.users(id) ON DELETE CASCADE`, `email TEXT` (lowercase trimmed `CHECK`, `UNIQUE (email)`), `created_at TIMESTAMPTZ`, `UNIQUE (user_id, id)`, `CHECK (uuid_extract_version(id) = 7)` | Multi-valued **User** email ownership (`4NF`) supporting composite ownership FKs. |
| `tayt_user.user_email_verifications` | `user_email_id UUID` | `FK -> tayt_user.user_emails(id) ON DELETE CASCADE`, `verified_at TIMESTAMPTZ` | Zero-null verification fact projection (`5NF`/`6NF`); avoids nullable `verified_at` on `user_emails`. |
| `tayt_user.user_primary_emails` | `user_id UUID` | `user_email_id UUID`, composite `FK (user_id, user_email_id) REFERENCES tayt_user.user_emails (user_id, id) ON DELETE CASCADE` | Enforces at most one primary email per **User** owned by that exact **User** without mutable `is_primary` boolean anomalies (`5NF`). |
| `tayt_admin.oauth_providers` | `id UUID` (`v7`) | `provider_key TEXT UNIQUE`, `issuer_uri TEXT UNIQUE`, `display_name TEXT`, `enabled BOOLEAN`, `created_at TIMESTAMPTZ`, `CHECK (uuid_extract_version(id) = 7)` (seeded with `'google'`, `'https://accounts.google.com'`, `'Google'`, `true`) | Provider catalog normalized out of identity rows (`3NF`/BCNF); client secrets stay in env vars. |
| `tayt_admin.oauth_identities` | `id UUID` (`v7`) | `user_id UUID FK -> tayt_user.users(id) ON DELETE CASCADE`, `provider_id UUID FK -> tayt_admin.oauth_providers(id)`, `subject TEXT`, `created_at TIMESTAMPTZ`, `UNIQUE (provider_id, subject)`, `CHECK (uuid_extract_version(id) = 7)` | Immutable OIDC `(iss, sub)` binding surviving upstream email changes (`4NF`/`5NF`). |
| `tayt_admin.oauth_authorization_requests` | `state_hash BYTEA` | `provider_id UUID FK -> tayt_admin.oauth_providers(id)`, `browser_binding_hash BYTEA NOT NULL CHECK (octet_length(browser_binding_hash) = 32)`, `nonce TEXT`, `pkce_code_verifier TEXT`, `redirect_uri TEXT`, `created_at TIMESTAMPTZ`, `expires_at TIMESTAMPTZ` | Ephemeral single-use OIDC handshake state keyed by SHA-256 hash of `state` and browser-bound via SHA-256 digest of `tayt_oauth_state` cookie (Login CSRF defense). |
| `tayt_admin.user_sessions` | `token_hash BYTEA` | `user_id UUID FK -> tayt_user.users(id) ON DELETE CASCADE`, `created_at TIMESTAMPTZ`, `expires_at TIMESTAMPTZ` | JVM-stateless opaque session store keyed by SHA-256 hash of raw cookie token. |

  - Enable `ALTER TABLE ... ENABLE ROW LEVEL SECURITY;` and `ALTER TABLE ... FORCE ROW LEVEL SECURITY;` on all five `tayt_user.*` tables with two explicit policies per table plus defense-in-depth `REVOKE`s:
    1. `FOR ALL TO tayt, tayt_admin USING (true) WITH CHECK (true)`: Required because both `tayt` and `tayt_admin` hold `NOBYPASSRLS` (`05-roles.sh`); permits `@AdminDatabase` first-login provisioning (when no `current_user_id` exists yet) and PostgreSQL's internal `tayt`-owned cross-schema foreign-key verification triggers (`tayt_admin.oauth_identities.user_id -> tayt_user.users.id` and `tayt_admin.user_sessions.user_id -> tayt_user.users.id`).
    2. `FOR SELECT` only `TO tayt_user` on `users`, `user_emails`, and `user_email_verifications` paired with explicit defense-in-depth `REVOKE INSERT, UPDATE, DELETE ON tayt_user.users, tayt_user.user_emails, tayt_user.user_email_verifications FROM tayt_user` (preventing `tayt_user` from mutating an email address in place without clearing verification), and self-scoped `FOR ALL TO tayt_user` on `user_profiles` and `user_primary_emails`, all matching `nullif(current_setting('tayt.current_user_id', true), '')::uuid` against internal UUIDv7 `id` (on `users`), `user_id` (on `user_profiles`, `user_emails`, `user_primary_emails`), or an `EXISTS` check on `tayt_user.user_emails` (on `user_email_verifications`), failing closed to zero rows whenever `tayt.current_user_id` is unset.
- **Rationale**: Eliminates update/deletion anomalies, nullable timestamp/provider columns, sequential ID enumeration, external account-creation timestamp leakage, and boolean primary-email flags while keeping OIDC subjects, PKCE verifiers, nonces, and session hashes physically unreadable (`permission denied`) to the `@Primary` `tayt_user` pool under `ADR-0006` and preventing in-place `user_emails` mutation by `tayt_user`.
- **Alternatives considered**:
  - *Denormalized `users(id, email, google_sub, display_name, is_email_verified)` table or sequential `BIGSERIAL` PKs*: Violates 3NF–5NF and leaks monotonic creation counts/timestamps externally.
  - *Exposing UUIDv7 directly as `users.id` in public APIs*: Leaks the exact millisecond a **User** (or future **Studio**) registered.
  - *Placing `users` and `user_emails` inside `tayt_admin`*: Forces ordinary **Individual** account/email queries onto the `@AdminDatabase` pool rather than exercising `@Primary` `tayt_user` + PostgreSQL RLS.

### 2. Dual `TransactionTemplate` Runners and Two-Phase OIDC Callback Transactions
- **Choice**:
  - Extend `DatabaseModuleConfiguration` (`:database`) to register two explicit transaction runners backed by `JdbcTransactionManager` + `TransactionTemplate`:
    - `@AdminDatabase` `AdminTransactionRunner` bound to `adminDataSource` (`tayt_admin`), executing multi-statement administrative and registration units of work atomically on a single `tayt_admin` connection with every SQL table explicitly schema-qualified (`tayt_admin.*`, `tayt_user.*`, independent of `tayt_admin`'s `tayt_admin, public` `search_path`).
    - `@Primary` `UserRlsTransactionRunner` bound to `userDataSource` (`tayt_user`), executing `SELECT set_config('tayt.current_user_id', :userId::text, true)` (`is_local = true`, using the internal UUIDv7 `users.id`) as the first statement inside the `TransactionTemplate` callback before invoking userland `JdbcClient` queries so pooled HikariCP connections automatically reset `tayt.current_user_id` on commit/rollback.
  - Split `GET /api/auth/callback/google` across two short `@AdminDatabase` transactions separated by lock-free outbound HTTP I/O:
    - **TX 1**: `DELETE FROM tayt_admin.oauth_authorization_requests WHERE state_hash = :stateHash AND browser_binding_hash = :browserBindingHash AND expires_at > :now RETURNING provider_id, nonce, pkce_code_verifier, redirect_uri` (opportunistically pruning expired rows and blocking cross-browser Login CSRF). Commits immediately.
    - **Outbound HTTPS (no DB connection held)**: Resolve discovery metadata and `NimbusJwtDecoder` via bounded `Caffeine` caches in `:server` (enforcing HTTPS-only `authorization_endpoint`, `token_endpoint`, and `jwks_uri` whenever the configured issuer URI uses `https://`), exchange `code` + `pkce_code_verifier` via `RestClient`, verify ID Token signature and claims (`iss`, `aud`, multi-audience `azp` matching `client_id`, `exp`, `nonce`, `email_verified = true`) via `NimbusJwtDecoder`, translate upstream discovery/token/JWKS outages to HTTP `503 application/problem+json`, and discard `access_token` / `refresh_token`.
    - **TX 2**: Resolve `(provider_id, subject)` in `tayt_admin.oauth_identities`; if absent, match verified lowercase `email` in `tayt_user.user_emails` JOIN `tayt_user.user_email_verifications` (linking the new `oauth_identities` row to the existing verified **User**) or insert a brand-new **User** (`users` with internal UUIDv7 `id` + external UUIDv4 `public_id` -> `user_profiles` -> `user_emails` -> `user_email_verifications` -> `user_primary_emails` -> `oauth_identities`), then insert `tayt_admin.user_sessions` and commit.
- **Rationale**: Prevents holding scarce HikariCP connections (`adminMaxPoolSize = 5`) open across external Google HTTPS latency on Java 25 virtual threads, guarantees atomic rollback if any of the seven new-**User** inserts fails, and prevents `state` replay and Login CSRF via atomic `DELETE ... RETURNING` bound to `browser_binding_hash`.
- **Alternatives considered**:
  - *Single `@Transactional` annotation spanning the entire callback method*: Violates `tayt-spring` connection-holding discipline across remote HTTP calls and risks binding to `@Primary userDataSource` instead of `adminDataSource`.

### 3. Thin-Spring `/api/auth/*` BFF Contract, `NimbusJwtDecoder` JOSE Verification, and Cookie Security
- **Choice**:
  - Define four explicit endpoints in `api/src/main/resources/openapi/openapi.json` and `AuthController` (`:api`):
    - `GET /api/auth/session` -> `200 application/json` (`{"authenticated": false, "googleLoginEnabled": boolean}` or `{"authenticated": true, "googleLoginEnabled": boolean, "user": {"id": uuid_v4_public_id, "displayName": string, "primaryEmail": string}}`, serializing `tayt_user.users.public_id` and never exposing internal UUIDv7 `tayt_user.users.id`). Returning `200` when signed out avoids spurious Chromium `SEVERE` network console logs on `401` fetches.
    - `GET /api/auth/login/google` -> `302` (`Location` redirect to Google `/authorize` with `response_type=code`, `scope=openid email profile`, `state`, `nonce`, `code_challenge`, `code_challenge_method=S256`, plus `Set-Cookie` for `tayt_oauth_state` with `HttpOnly; SameSite=Lax; Path=/api/auth/callback/google`) or `503 application/problem+json` when `TAYT_AUTH_GOOGLE_CLIENT_ID` / `TAYT_AUTH_GOOGLE_CLIENT_SECRET` are unconfigured or discovery is unavailable.
    - `GET /api/auth/callback/google` -> `302` (`Location: /` + `Set-Cookie` setting `tayt_session` and expiring `tayt_oauth_state`) on success, or `400` / `401` / `503` `application/problem+json` (with optional `Set-Cookie` expiring `tayt_oauth_state` with `Max-Age=0`) on missing/invalid parameters, failed state/browser-binding/nonce/signature/`azp`/email verification, or unconfigured/unavailable upstream provider.
    - `POST /api/auth/logout` -> `204` (deleting `tayt_admin.user_sessions` row and clearing cookie with `Max-Age=0`), or `403 application/problem+json` if `Sec-Fetch-Site` is `cross-site` or an `Origin` header is present and does not match the configured public base origin (`TAYT_PUBLIC_BASE_URL`, defaulting to `http://localhost:8080`).
  - Cookie format: 32 bytes (`256` bits) from `SecureRandom` Base64URL-encoded without padding in both `tayt_session` (`HttpOnly; SameSite=Lax; Path=/; Max-Age=<ttl>`, storing only `SHA-256(rawToken)` in `tayt_admin.user_sessions.token_hash`) and `tayt_oauth_state` (`HttpOnly; SameSite=Lax; Path=/api/auth/callback/google; Max-Age=<ttl>`, storing only `SHA-256(rawCorrelationToken)` in `tayt_admin.oauth_authorization_requests.browser_binding_hash`), both adding `Secure` automatically whenever `TAYT_PUBLIC_BASE_URL` uses `https://`.
  - Add BOM-managed `org.springframework.security:spring-security-oauth2-jose` and `com.github.ben-manes.caffeine:caffeine` exclusively to `:server` (`gradle/libs.versions.toml` + `server/build.gradle.kts`) so `NimbusJwtDecoder` performs standard RS256 JWKS key caching/rotation and JWT timestamp/claim validation (`iss`, `aud`, `azp`, `exp`, `nonce`) and `Caffeine` bounds in-memory discovery/decoder caching without pulling in `spring-boot-starter-security-oauth2-client` or `HttpSession`.
  - Update `docker/haproxy/haproxy.cfg` so `http-after-response set-status 500 if { status 502 503 504 } !{ res.hdr(Content-Type) -i -m sub application/problem+json }` preserves intentional backend `:server` HTTP `503 application/problem+json` responses on `/api/auth/*` while retaining gateway `500 {"status":"DOWN"}` normalization for non-ProblemDetail `502`/`503`/`504` failures.
  - When `TAYT_AUTH_GOOGLE_ISSUER_URI` overrides the default `https://accounts.google.com` (for hermetic `:integration` testing), `:server` synchronizes the `google` row's `issuer_uri` in `tayt_admin.oauth_providers` via `@AdminDatabase` on first auth use so `NimbusJwtDecoder` `iss` validation and relational provider metadata stay consistent.
- **Rationale**: Preserves 1:1 `OpenApiRouteParityTest` compliance (`ADR-0004`), preserves backend `503 application/problem+json` across HAProxy without adding new routing ACLs (`ADR-0008`), prevents Login CSRF, delegates cryptographic JWT/JWKS verification to Spring Security's standard JOSE library with bounded `Caffeine` caching, and keeps session state 100% database-backed and revocable.
- **Alternatives considered**:
  - *`spring-boot-starter-security-oauth2-client` `SecurityFilterChain`*: Intercepts `/oauth2/authorization/*` and `/login/oauth2/code/*` in Servlet filters outside `RequestMappingHandlerMapping` (breaking `OpenApiRouteParityTest` and requiring new HAProxy ACLs) and defaults to `HttpSession` storage.
  - *Stateless self-issued JWT session cookies*: Cannot revoke active sessions immediately on `POST /api/auth/logout` without reintroducing a server-side denylist.

### 4. Module Seam Across `:common`, `:api`, `:database`, and `:server`
- **Choice**:
  - `:common`: Pure Java 25 helpers with zero Spring dependencies—specifically RFC 9562 **UUIDv7** and **UUIDv4** generators (`SecureRandom`-backed) plus distinct `record` identifier value wrappers (such as internal `UserId` validating version `7` vs. external `PublicUserId` validating version `4` so internal UUIDv7 user keys cannot accidentally cross into public API DTOs) and SHA-256 / Base64URL token digest utilities.
  - `:api`: `openapi.json`, `org.larpconnect.tayt.api.auth` `record` DTOs (accepting `PublicUserId` / UUIDv4 for external user representation), `AuthService` port interface, RFC 9457 `ProblemDetail` response builder (`instance` set explicitly per Spring Framework `7.1+`), and `AuthController` wired in `ApiModuleConfiguration`. Zero dependency on `:database` or `org.springframework.security..`.
  - `:database`: `AdminTransactionRunner`, `UserRlsTransactionRunner`, and `org.larpconnect.tayt.database.auth` / `org.larpconnect.tayt.database.user` JDBC repositories + domain records wired in `DatabaseModuleConfiguration`. Zero dependency on `:api` or `org.springframework.security..`.
  - `:server`: `org.larpconnect.tayt.server.auth` implementing `AuthService`, `Caffeine`-cached OIDC Discovery + token `RestClient` adapter (with explicit connect/read timeouts and HTTPS-only endpoint enforcement for `https://` issuers), and `NimbusJwtDecoder` validator (including `azp` multi-audience checks and `503` mapping for upstream outages), wired into `:server` and enforced via ArchUnit in `:integration` (forbidding `org.springframework.security..` in `:common`, `:api`, `:database`, and `:migration`).
- **Rationale**: Honors `ADR-0003` and `ArchitectureIntegrationTest` module DAG invariants (`api` and `database` remain mutually independent leaves composed solely by `:server`), prevents accidental external serialization of internal UUIDv7 user keys at compile time, and keeps every class well under Checkstyle's 500-SLOC / 50-method-SLOC / complexity-10 limits under **IOSP-Lite** and **Pure Factory Isolation**.
- **Alternatives considered**:
  - *Allowing `:api` to depend on `:database` or passing untyped `java.util.UUID` everywhere*: Rejected because untyped `UUID` parameters make swapping internal UUIDv7 `id` and external UUIDv4 `public_id` a silent runtime bug, and `:api -> :database` breaks the enforced module DAG in `ArchitectureIntegrationTest`.

### 5. SolidJS Signed-Out / Signed-In Views and Hermetic Testcontainers OIDC Verification
- **Choice**:
  - Update `:frontend` (`frontend/src/`):
    - Regenerate `frontend/src/api/openapi-schema.d.ts` from `openapi.json` and add `frontend/src/api/authClient.ts` (`fetchAuthSession`, `logoutSession`).
    - Update `App.tsx` so health polling (`GET /healthz`) continues to drive `[data-testid="health-status"]` in the persistent `<header>`, and when `/healthz` reports `UP`, fetches `GET /api/auth/session` to render inside `<main>` either:
      - `SignedOutWelcomeCard` (`data-testid="signed-out-view"`): welcoming visitors to **Skein** with an `<a href="/api/auth/login/google" data-testid="google-login-link">Sign in with Google</a>` CTA (or a configuration notice when `googleLoginEnabled` is `false`).
      - `SignedInWorkspaceCard` (`data-testid="signed-in-view"`): displaying a clearly distinct authenticated workspace with the **User**'s `displayName`, `primaryEmail`, and a `<button data-testid="logout-button">Sign out</button>` invoking `POST /api/auth/logout` and transitioning back to `SignedOutWelcomeCard`.
    - When `/healthz` reports `DOWN`, skip `/api/auth/session` (or treat backend unavailability cleanly as signed-out degraded mode) so stopping `server` in Cucumber outage scenarios emits zero unexpected `SEVERE` browser console errors.
  - Update `:integration`:
    - Build a lightweight, self-contained hermetic OIDC provider stub container in `:integration` (attached to `tayt-internal` with network alias `oidc-stub`, holding an ephemeral per-run `2048`-bit RSA keypair generated via `KeyPairGenerator`) serving `/.well-known/openid-configuration`, `/authorize` (validating `client_id`, `redirect_uri`, `code_challenge_method=S256`, storing `nonce` + `code_challenge`, and immediately issuing a `302` redirect back to `redirect_uri?code=...&state=...` so headless Chromium completes sign-in deterministically without interactive external prompts), `/token` (verifying PKCE `S256` `code_verifier` against `code_challenge` and signing a real RS256 ID Token with `nonce`, `sub`, `email`, `email_verified: true`, `name`), and `/jwks`.
    - Configure `ServingStackFixture` to pass `TAYT_AUTH_GOOGLE_CLIENT_ID`, `TAYT_AUTH_GOOGLE_CLIENT_SECRET`, `TAYT_AUTH_GOOGLE_ISSUER_URI=http://oidc-stub:<port>`, and `TAYT_PUBLIC_BASE_URL=http://haproxy:8080` to `ComposeContainer`, while keeping those four variables optional (`${VAR:-}`) in `compose.yaml` so standalone `docker compose up` without Google credentials still boots cleanly.
- **Rationale**: Exercises 100% of the production code path—browser anchor navigation, HAProxy `/api/auth/*` routing, PKCE `S256` generation and verification, RS256 JWKS key discovery and `NimbusJwtDecoder` validation, dual-schema 3NF–5NF inserts (including internal UUIDv7 `users.id` vs. external UUIDv4 `users.public_id`), `HttpOnly` cookie storage in Chromium, RLS userland queries, and `POST /api/auth/logout` revocation—with zero external internet dependency or mocks inside `:server`.
- **Alternatives considered**:
  - *Mocking `AuthService` or skipping browser OIDC redirects in `:integration`*: Leaves cookie attributes, `302` redirect URIs through HAProxy, JWKS signature verification, and cross-schema RLS transaction wiring untested end-to-end.

## Risks / Trade-offs

- **[Risk] Accidental leakage of internal UUIDv7 `tayt_user.users.id` instead of external UUIDv4 `tayt_user.users.public_id` in `/api/*` payloads** -> Mitigation: Enforce `CHECK (uuid_extract_version(id) = 7)` and `CHECK (uuid_extract_version(public_id) = 4)` in PostgreSQL DDL, wrap internal `UserId` (`v7`) and external `PublicUserId` (`v4`) in distinct `@NullMarked` Java 25 `record` types in `:common` with version checks, and assert UUID version `4` on `GET /api/auth/session` `user.id` in unit and `:integration` Cucumber tests.
- **[Risk] `NOBYPASSRLS` on `tayt_admin` and `tayt` blocks first-login `INSERT`s or cross-schema FK trigger checks once `FORCE ROW LEVEL SECURITY` is enabled on `tayt_user.*`** -> Mitigation: Define explicit `FOR ALL TO tayt, tayt_admin USING (true) WITH CHECK (true)` RLS policies on all five `tayt_user` tables alongside restrictive `TO tayt_user` policies, and verify both `tayt_admin` registration writes and `tayt_user` RLS isolation in `:integration` Cucumber scenarios against PostgreSQL 19.
- **[Risk] `tayt_admin` role `search_path` (`tayt_admin, public`) omits `tayt_user`, causing `relation does not exist` errors during `@AdminDatabase` registration** -> Mitigation: Schema-qualify every table reference (`tayt_admin.*`, `tayt_user.*`) across all Flyway migrations and `:database` `JdbcClient` SQL statements.
- **[Risk] Pooled HikariCP connections on `userDataSource` leak `tayt.current_user_id` across virtual-thread requests** -> Mitigation: Always invoke `set_config('tayt.current_user_id', ?, true)` (`is_local = true`) inside `UserRlsTransactionRunner`'s `TransactionTemplate` boundary so PostgreSQL automatically clears the setting when the transaction ends, and test pool reuse explicitly.
- **[Risk] Outbound Google token/JWKS latency exhausts `adminDataSource` (`maxPoolSize = 5`) under concurrent sign-ins** -> Mitigation: Commit TX 1 (`DELETE ... RETURNING` on `oauth_authorization_requests`) before making any `RestClient` or `NimbusJwtDecoder` network call, and set explicit connect/read timeouts on the OIDC `RestClient`.
- **[Risk] Unauthenticated `401` or backend-down `500` fetches trigger Chromium `Level.SEVERE` console log failures in `:integration`** -> Mitigation: Return HTTP `200` `{"authenticated": false, ...}` for unauthenticated `GET /api/auth/session` and gate initial session fetching in `App.tsx` on `/healthz` reporting `UP`.

## Migration Plan

1. **Pre-Launch Flyway `V2` Execution**: On container startup, `docker/server/entrypoint.sh` runs `:migration` as role `tayt`, applying `V2__create_identity_and_oauth_tables.sql` (creating the 9 `tayt_user` / `tayt_admin` tables with `uuid_extract_version` checks, composite FKs, indexes, Google provider seed, and RLS policies) before scrubbing `TAYT_DATABASE_MIGRATION_*` variables and `exec`-ing `:server`.
2. **Backward-Compatible Local & CI Compose Boot**: `compose.yaml` forwards `TAYT_AUTH_GOOGLE_CLIENT_ID`, `TAYT_AUTH_GOOGLE_CLIENT_SECRET`, `TAYT_AUTH_GOOGLE_ISSUER_URI`, and `TAYT_PUBLIC_BASE_URL` with empty defaults (`${VAR:-}`), so existing four-password `docker compose up --build` workflows continue booting and passing `/healthz` without requiring a Google Cloud OAuth app; setting the client ID and secret immediately enables live Google sign-in at `http://localhost:8080/`.
3. **Rollback Strategy**: Because `V2` only adds new tables in `tayt_user` and `tayt_admin` without altering `V1` schemas or existing endpoints, rolling back `:server` and `:frontend` images leaves `/healthz` and static serving unaffected; full schema rollback in pre-production environments drops the nine `V2` tables as role `tayt` (or resets ephemeral volumes with `docker compose down -v`).

## Open Questions

- No unresolved technical questions remain and no in-force ADRs (`ADR-0001` through `ADR-0008`) require supersession.
- Three new durable architectural decisions introduced by this design qualify for repository-level ADRs in the `adr` phase:
  1. `ADR-0009`: Model global **User** identity, emails, **Profiles**, OIDC bindings, and server sessions in 3NF–5NF partitioned across `tayt_user` (with `FORCE ROW LEVEL SECURITY` scoped via transaction-local `tayt.current_user_id`) and `tayt_admin` (schema-isolated auth/session mechanics).
  2. `ADR-0010`: Authenticate browser sessions via a Thin-Spring `/api/auth/*` BFF OIDC flow (`RestClient` + `spring-security-oauth2-jose` `NimbusJwtDecoder`) with SHA-256-hashed opaque database session cookies and discarded upstream OAuth tokens.
  3. `ADR-0011`: Forbid sequential entity identifiers repository-wide; standardize on RFC 9562 **UUIDv7** for all internal primary keys and non-privacy-sensitive external IDs, paired with dedicated **UUIDv4** `public_id` columns for externally exposed **User** and **Studio** identifiers.

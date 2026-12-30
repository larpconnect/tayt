## Context

**Tayt** (**Skein**) completed Slice 1 of **Studio** onboarding (`add-studio-onboarding-foundation`, `ADR-0017`), delivering YAML-bootstrapped **Instance Admin** privileges (`tayt_admin.instance_admins`), 3NF–5NF **Studio** persistence (`tayt_user.{studios, studio_descriptions, studio_admins}`), disjoint `[a-z]`-leading non-UUID kebab-case **Aliases**, and `ADMIN_ONLY` / `SELF_SERVE` registration modes with race-free per-**User** ownership quotas.

Slice 2 (`add-studio-magic-link-invites`) delivers the `INVITE_ONLY` registration mode and single-use magic-link **Studio** invitations end-to-end as a **Steel Wire** vertical slice (leaving `ADMIN_APPROVAL` for Slice 3: `add-studio-approval-workflow`).

Prior repository ADRs reviewed before authoring this design (`ADR-0001` through `ADR-0017`, highest existing sequence number `0017`):
- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`, in force): Enforces Spotless, Checkstyle (`500` file SLOC, `50` method SLOC, `10` cyclomatic complexity, `200` NPath complexity), ErrorProne + NullAway (**Null-Marked**), SpotBugs + FindSecBugs, and JaCoCo (`85%` line / `90%` branch).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`, in force): Centralizes dependencies in `gradle/libs.versions.toml` (**Version Catalog**) constrained via `:parent` and `:bom` **Java Platforms** (this slice requires zero new third-party dependencies).
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`, in force): Confines each library module (`:api`, `:database`) to one explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** at its root package (`org.larpconnect.tayt.<module>`), assembled exclusively at `:server`'s **Module Composition Root** (`ServerApplication`).
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`, in force): Mandates canonical OpenAPI `3.1` JSON schemas (`openapi.json`), `@NullMarked` Java 25 `record` DTOs, split route-parity checks across `:api` and `:server`, and JSON Schema `2020-12` wire validation.
- `adr/0005-standalone-spring-free-flyway-migration-cli.md` (`accepted`, in force): Executes `V6__add_studio_invites.sql` inside the Spring-free `:migration` CLI before `docker/server/entrypoint.sh` scrubs `TAYT_DATABASE_MIGRATION_*` and `exec`s `:server`.
- `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` (`accepted`, in force): Isolates `tayt` (DDL owner), `tayt_admin` (`@AdminDatabase` 5-connection HikariCP pool), and `tayt_user` (`@Primary` 10-connection RLS HikariCP pool).
- `adr/0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md` (`accepted`, in force) and `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md` (`accepted`, in force): Govern `:frontend` OpenAPI TypeScript drift checks, Caddy **Static Web Tier** (`404` on unmapped paths without SPA `index.html` fallback), and HAProxy **Front Door Proxy** split routing.
- `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md` (`accepted`, in force): Establishes 3NF–5NF `NOT NULL` schema decomposition and `SHA-256` `BYTEA` digest storage for secrets in `tayt_admin`.
- `adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md` (`accepted`, superseded by `ADR-0015`, preserved byte-identical).
- `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md` (`accepted`, in force): Mandates RFC 9562 UUIDv7 internal/entity identifiers by default, reserving dedicated UUIDv4 `public_id` columns specifically for **Users** and **Studios**, and forbids sequential IDs.
- `adr/0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md` (`accepted`, in force): Standardizes single-line ECS JSON logging (never logging raw secret tokens) and `X-Trace-Id` **Correlation ID** headers.
- `adr/0013-adopt-google-aip-resource-oriented-http-json-conventions-under-api-v1.md` (`accepted`, in force): Mandates Google AIP resource names (`"studioInvites/<uuidv7>"`, `"studios/<uuidv4>"`), camelCase fields, `:customVerb` actions (`:revoke`, `:inspect`), cursor pagination (`pageSize`, `pageToken`, `nextPageToken`), and RFC 9457 `ProblemDetail` responses under `/api/v1`.
- `adr/0014-expose-read-only-admin-tables-to-userland-and-decompose-optional-profile-facts.md` (`accepted`, in force): Establishes `1:0..1` `NOT NULL` projection tables for optional attributes and opt-in-only cross-schema `SELECT` grants from `tayt_admin` to `tayt_user`.
- `adr/0015-adopt-spring-security-filter-chain-spa-csrf-and-hashed-admin-storage-spis.md` (`accepted, supersedes ADR-0010`, in force): Governs `:server`'s Spring Security 7 `SecurityFilterChain`, `csrf.spa()` (`XSRF-TOKEN` / `X-XSRF-TOKEN`), and `302 -> /` post-login redirects.
- `adr/0016-standardize-layered-yaml-configtree-and-explicit-record-configuration-properties.md` (`accepted`, in force): Standardizes layered `application.yaml` / `/etc/tayt/tayt.yaml` / `/run/secrets/tayt/` binding into module-scoped `@EnableConfigurationProperties` Java 25 `record`s without `@Value` or `@ConfigurationPropertiesScan`.
- `adr/0017-partition-instance-admins-and-directory-readable-studios-with-non-uuid-aliases.md` (`accepted`, in force): Governs `tayt_admin.instance_admins`, `tayt_user.{studios, studio_descriptions, studio_admins}`, disjoint `[a-z]` non-UUID **Aliases**, dedicated `@AdminDatabase` Studio creation bulkhead (`tayt.studios.create.max-concurrency: 2`), and `SELECT ... FOR NO KEY UPDATE` per-**User** quota serialization.

### C4 Architecture Views (Strict C4 Notation)

#### Level 2 — C4 Container Diagram (`Tayt` Studio Magic-Link Invites Slice)

```mermaid
flowchart TB
  instanceAdminActor["Instance Admin
[Person]
Mints single-use Studio magic-link invites (<origin>/#invite=<token>), monitors invite audit list, and revokes unused links"]

  inviteeActor["Invited Prospective Studio Admin
[Person]
Opens <origin>/#invite=<token> (often signed out or brand-new), signs in via Google OIDC, completes User onboarding, and redeems invite to create a Studio"]

  googleOidc["Google OIDC Provider (or Hermetic OIDC Stub)
[External Software System]
Authenticates Users via OAuth 2.0 Authorization Code + PKCE S256 without ever seeing the client-side #invite fragment"]

  yamlConfig["Instance YAML & Secret Tree (/etc/tayt/tayt.yaml + /run/secrets/tayt/)
[External Configuration Mounts]
Declares tayt.studios.registration.mode (ADMIN_ONLY | INVITE_ONLY | SELF_SERVE), invite-ttl (7d), and sum-bounded bulkheads (create: 1, invites: 1, invites.inspect: 1)"]

  subgraph taytSystem["Tayt [Software System]"]
    haproxy["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Routes /healthz and /api/* to server:8080 and GET / to frontend:8080; #invite=<token> fragment never crosses HTTP"]

    frontendStatic["Static Web Tier (frontend)
[Container: Caddy 2.11 Alpine, non-root & read-only]
Serves compiled SolidJS App at / (preserving 404 on unknown paths); App stashes #invite in sessionStorage & scrubs URL bar"]

    migrationCli["Pre-Launch Migration CLI (:migration)
[Container Process: Standalone Java 25 Flyway CLI]
Applies V1..V6 (adding 3NF-5NF tayt_admin.studio_invites + 4 1:0..1 constraint/lifecycle tables) as role tayt"]

    serverApp["Tayt Runtime Server (:server)
[Container Process: Java 25 LTS / Spring Boot 4.2]
Serves /api/v1/studioInvites (Create, List, :revoke, :inspect) and atomic inviteToken redemption on POST /api/v1/studios"]

    database["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 + PostGIS 3.7]
Stores SHA-256 invite digests and 1:0..1 projections strictly in tayt_admin (zero tayt_user grants); stores Studios in tayt_user"]
  end

  instanceAdminActor -->|"Mints, lists, & revokes invites via /api/v1/studioInvites* [HTTPS/HTTP]"| haproxy
  instanceAdminActor -.->|"Shares <origin>/#invite=<raw_token> out-of-band"| inviteeActor
  inviteeActor -->|"Loads /#invite=<token> (browser strips fragment), signs in, & posts inviteToken in JSON body [HTTPS/HTTP]"| haproxy
  yamlConfig -.->|"Loaded at startup via spring.config.import"| serverApp
  haproxy -->|"Forwards GET / and static assets [HTTP :8080]"| frontendStatic
  haproxy -->|"Forwards /healthz and /api/* [HTTP :8080]"| serverApp
  migrationCli -->|"Executes V1..V6 DDL as role tayt [JDBC :5432]"| database
  serverApp -->|"Verifies OIDC discovery, code exchange, & JWKS [HTTPS/HTTP]"| googleOidc
  serverApp -->|"Studio invite DML/inspect & atomic Studio+redemption writes as tayt_admin; Studio/session reads as tayt_user RLS [JDBC :5432]"| database
```

#### Level 3 — C4 Component Diagram (`:server`, `:api`, `:database`, `:common`, and `:frontend` Invite Components)

```mermaid
flowchart TB
  browserSpa["SolidJS Web App (:frontend)
[Browser SPA]
Captures #invite=<token> -> sessionStorage + history.replaceState, calls :inspect & POST /api/v1/studios, and renders Instance Admin Studio Invites panel"]

  pgDb["PostgreSQL 19 Database (database)
[Container: tayt_admin.studio_invite* & tayt_user.studio*]"]

  subgraph serverJvm["Runtime Server Process (:server — Spring Boot 4.2 on Java 25 Virtual Threads)"]
    secChain["TaytSecurityConfiguration & SecurityFilterChain
[Component: :server.security]
Authenticates tayt_session cookie -> TaytAuthenticatedPrincipal and enforces csrf.spa() (X-XSRF-TOKEN) on POST /api/v1/studioInvites* and POST /api/v1/studios"]

    subgraph apiModule[":api Module (org.larpconnect.tayt.api)"]
      studioCtrl["StudioController & StudioInputValidator
[Component: Spring MVC @RestController]
Validates optional inviteToken (mutually exclusive with ownerEmail) on POST /api/v1/studios"]

      inviteCtrl["StudioInviteController & StudioInviteInputValidator
[Component: Spring MVC @RestController]
Serves POST /api/v1/studioInvites, GET /api/v1/studioInvites, POST /api/v1/studioInvites:inspect, and POST /api/v1/studioInvites/{studioInvite}:revoke"]

      studioSpis["StudioService & StudioInviteService SPIs
[Component: @NullMarked Interfaces & Record DTOs]
Decouples :api HTTP layer from :server orchestration and :database JDBC"]
    end

    subgraph serverModule[":server Module (org.larpconnect.tayt.server)"]
      studioProps["StudioProperties -> StudioRegistrationSettings & ConfigurationStartupGuard
[Component: @ConfigurationProperties Records]
Binds mode (ADMIN_ONLY | INVITE_ONLY | SELF_SERVE), invite-ttl (7d), and sum-bounded bulkheads (create: 1, invites: 1, invites.inspect: 1; sum < auth.admin.max-concurrency)"]

      inviteSvc["DefaultStudioInviteService & Split Invite Bulkheads
[Component: Application Service]
Mints 256-bit OpaqueTokenGenerator tokens, hashes via TokenDigests.sha256, enforces Instance Admin access on Create/List/:revoke (invites bulkhead), and serves non-PII :inspect (invites.inspect bulkhead)"]

      studioSvc["DefaultStudioService & StudioCreateBulkhead
[Component: Application Service]
Routes inviteToken-backed POST /api/v1/studios into atomic cross-mode, quota-exempt Studio creation + invite redemption"]
    end

    subgraph dbModule[":database Module (org.larpconnect.tayt.database)"]
      inviteRepo["StudioInviteRepository
[Component: @AdminDatabase JdbcClient Repository]
Persists studio_invites + 1:0..1 email_restrictions/labels, lists DESC keyset pages, revokes FOR NO KEY UPDATE, and evaluates non-PII :inspect"]

      studioRepo["StudioRepository
[Component: Dual-Pool JdbcClient Repository]
Locks user & studio_invites FOR NO KEY UPDATE on @AdminDatabase, verifies invite state/email, and inserts studio + studio_admins + studio_invite_redemptions atomically"]
    end

    subgraph commonModule[":common Module (org.larpconnect.tayt.common)"]
      inviteIds["StudioInviteId (UUIDv7), OpaqueTokenGenerator, & TokenDigests
[Component: @Immutable Value & Crypto Helpers]
Provides UUIDv7 invite resource IDs, 256-bit Base64URL tokens, and 32-byte SHA-256 digests"]
    end
  end

  browserSpa -->|"Sends JSON bodies with X-XSRF-TOKEN (never token in URL)"| secChain
  secChain -->|"Dispatches"| studioCtrl
  secChain -->|"Dispatches"| inviteCtrl
  studioCtrl -->|"Calls"| studioSpis
  inviteCtrl -->|"Calls"| studioSpis
  studioSvc -.->|"Implements"| studioSpis
  inviteSvc -.->|"Implements"| studioSpis
  studioProps -->|"Configures"| studioSvc
  studioProps -->|"Configures"| inviteSvc
  inviteSvc -->|"Uses"| inviteIds
  inviteSvc -->|"Executes via"| inviteRepo
  studioSvc -->|"Executes via"| studioRepo
  inviteRepo -->|"tayt_admin JDBC"| pgDb
  studioRepo -->|"tayt_admin writes & tayt_user RLS reads"| pgDb
```

#### C4 Boundary Notes & Assumptions
- **Zero Container or Proxy Topology Drift**: Caddy (`docker/frontend/Caddyfile`) and HAProxy (`docker/haproxy/haproxy.cfg`) remain completely unchanged. Because `<origin>/#invite=<raw_token>` targets `/` with a client-only RFC 3986 fragment, Caddy serves `index.html` at `/` while continuing to return HTTP `404` on unmapped paths (`/nonexistent`), and Google OIDC continues redirecting `302 -> /` without server-side return-URL state.
- **Strict `tayt_admin` Schema Isolation**: Unlike `tayt_admin.instance_admins` (`ADR-0017`), none of the five `tayt_admin.studio_invite*` tables receive a `GRANT SELECT ... TO tayt_user`. Every invite operation executes on `@AdminDatabase` behind three split, sum-bounded bulkheads—`tayt.studios.create.max-concurrency: 1` (`POST /api/v1/studios` creation/redemption), `tayt.studios.invites.max-concurrency: 1` (**Instance Admin** Create, List, and `:revoke`), and `tayt.studios.invites.inspect.max-concurrency: 1` (user-facing `POST /api/v1/studioInvites:inspect`)—enforced in `ConfigurationStartupGuard` as `create + invites + invites.inspect < tayt.auth.admin.max-concurrency` (`1 + 1 + 1 = 3 < 4`).
- **Assumptions**: `tayt.studios.registration.invite-ttl` is configured at the instance level in YAML (`7d` default) without a per-invite TTL override in Slice 2; `ADMIN_APPROVAL` remains rejected at startup until Slice 3 lands.

## Goals / Non-Goals

**Goals:**
- Unlock `INVITE_ONLY` in `tayt.studios.registration.mode` (`ADMIN_ONLY` | `INVITE_ONLY` | `SELF_SERVE`) alongside `tayt.studios.registration.invite-ttl: 7d` (`1m..90d`) and split, sum-bounded `@AdminDatabase` bulkheads (`tayt.studios.create.max-concurrency: 1`, `tayt.studios.invites.max-concurrency: 1`, and `tayt.studios.invites.inspect.max-concurrency: 1`, enforced as `create + invites + invites.inspect < tayt.auth.admin.max-concurrency`).
- Ship `V6__add_studio_invites.sql` establishing 3NF–5NF `NOT NULL` tables strictly in `tayt_admin` (`studio_invites`, `studio_invite_email_restrictions`, `studio_invite_labels` `< 256` chars, `studio_invite_redemptions`, and `studio_invite_revocations`) with zero `tayt_user` privileges, forced `tayt`/`tayt_admin` RLS, and permanent audit retention.
- Expose spec-first Google AIP `/api/v1/studioInvites` (`POST` returning one-time raw `inviteToken`, cursor-paginated `GET`, `POST /api/v1/studioInvites/{studioInvite}:revoke`, and non-PII `POST /api/v1/studioInvites:inspect`) plus optional `inviteToken` redemption on `POST /api/v1/studios`.
- Allow a valid `inviteToken` on `POST /api/v1/studios` to authorize creating one **Studio** across **any** registration mode (`ADMIN_ONLY`, `INVITE_ONLY`, or `SELF_SERVE`), bypassing `max-owned-studios-per-user` on that creation while letting the resulting `tayt_user.studio_admins` row count naturally toward future uninvited `SELF_SERVE` checks.
- Preserve `/#invite=<raw_token>` magic links client-side in `sessionStorage` (immediately scrubbing `#invite=...` from the address bar) across unauthenticated Google OIDC sign-in, `EMAIL_MISMATCH` account switching, and first-time **User** onboarding, and provide an **Instance Admin** workspace panel to mint, copy, list, and revoke magic links.
- Verify all PostgreSQL constraints/ACLs, HTTP OpenAPI `3.1` contracts, concurrency guarantees, and headless Chromium magic-link journeys in `:integration`.

**Non-Goals:**
- `ADMIN_APPROVAL` mode, `tayt_admin.studio_requests`, pending cross-table **Alias** reservation, and `:approve` / `:reject` workflows (deferred to **Slice 3: `add-studio-approval-workflow`**).
- Outbound email delivery / SMTP integration (magic links are copied and shared out-of-band by **Instance Admins**).
- Per-invite custom expiration picker in the UI/API (uses instance-level `tayt.studios.registration.invite-ttl` in Slice 2).
- Multi-use ("N redemptions") invite codes (every **Studio** invite is strictly single-use: `1:0..1` `studio_invite_redemptions`).

## Decisions

### Decision 1: Fragment-Based `/#invite=<raw_token>` Browser Handoff + `sessionStorage` Continuity Across OIDC Sign-In and User Onboarding

- **Choice**: Format shareable magic links as `<publicBaseUrl>/#invite=<raw_token>` where `<raw_token>` is a 43-character unpadded Base64URL string carrying 256 bits of `SecureRandom` entropy (`OpaqueTokenGenerator.DEFAULT_TOKEN_BYTES = 32`). On **App** startup (before initiating health/session fetches):
  1. Parse `window.location.hash` for an `invite` parameter matching `^[A-Za-z0-9_-]{43}$` (or surface an immediate invalid-link banner and scrub if `#invite=` is malformed).
  2. Write `<raw_token>` into `window.sessionStorage` under a dedicated key (`tayt.pendingStudioInviteToken`) and immediately execute `window.history.replaceState(null, "", window.location.pathname + window.location.search)` so `#invite=...` disappears from the address bar and browser history entry.
  3. Keep `<raw_token>` in tab-scoped `sessionStorage` across `GET /api/auth/login/google` -> Google OIDC -> `GET /api/auth/callback/google` (`302 -> /`) and across `POST /api/v1/users/me:completeOnboarding`.
  4. Once `authenticated && user.onboardingCompleted`, call `POST /api/v1/studioInvites:inspect` with `{ inviteToken }` in the JSON request body:
     - When `status === "USABLE"`, render an active invite banner (showing `expireTime` and a **"Dismiss invite"** control) and unlock the **"Create studio"** form even when `studioRegistration.canCreateStudio` is `false`; upon `201 Created` from `POST /api/v1/studios`, clear `sessionStorage`.
     - When `status === "EMAIL_MISMATCH"`, explain that the invite is restricted to a different verified email address and offer **"Sign out to switch account"** (which preserves `tayt.pendingStudioInviteToken` across that logout so the **User** can immediately sign in with their other Google account in the same tab) alongside **"Dismiss invite"**.
     - On ordinary **"Sign out"** (outside the explicit switch-account action) or explicit **"Dismiss invite"**, remove `tayt.pendingStudioInviteToken` from `sessionStorage`.
- **Rationale**:
  - **Zero HTTP / log / Referer leakage**: Per RFC 3986, the `#fragment` is never transmitted in HTTP request lines to HAProxy or Caddy, never recorded in proxy access logs, never sent in `Referer` headers, and never echoed through OAuth `redirect_uri` parameters.
  - **Preserves Caddy static hardening (`ADR-0008`)**: Because the HTTP path is `/`, Caddy continues serving `index.html` without enabling catch-all SPA `try_files` rewrites that would break our contract of returning HTTP `404` on unknown static paths.
  - **Tab-scoped isolation**: `sessionStorage` survives full-page top-level navigation to the OIDC provider and back to `/` within the same browser tab, while automatically vanishing when the tab closes (unlike `localStorage`, which would linger indefinitely on shared computers).
- **Alternatives Considered**:
  - *Path-based `/studio-invites/<raw_token>` with Caddy `try_files` SPA fallback*: Rejected because it transmits the raw bearer secret in the initial HTTP `GET` request line (exposing it to reverse-proxy access logs) and requires relaxing Caddy's static `404` posture.
  - *Server-side pre-login cookie via `GET /api/auth/invite?token=<raw_token>`*: Rejected because query strings leak bearer secrets into proxy logs and browser history, and require extra cookie lifecycle plumbing when `sessionStorage` already survives same-tab OIDC redirects cleanly.

### Decision 2: 3NF–5NF `tayt_admin`-Isolated `V6__add_studio_invites.sql` Schema with Hashed Tokens, `1:0..1` Constraints/Lifecycles, and Permanent Audit Retention

- **Choice**: Add `V6__add_studio_invites.sql` in `:migration` creating five `NOT NULL` tables in `tayt_admin` with **zero** `GRANT`s to `tayt_user` and `ENABLE` + `FORCE ROW LEVEL SECURITY` (`FOR ALL TO tayt, tayt_admin USING (true) WITH CHECK (true)`):
  1. `tayt_admin.studio_invites`:
     - `id UUID PRIMARY KEY` (`CHECK (uuid_extract_version(id) IS NOT DISTINCT FROM 7)` — per `ADR-0011`, UUIDv7 is used for all entities other than `users` and `studios`, and serves directly as the Google AIP resource ID `studioInvites/<id>`),
     - `token_sha256 BYTEA NOT NULL UNIQUE` (`CHECK (octet_length(token_sha256) = 32)`),
     - `created_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT`,
     - `created_at TIMESTAMPTZ NOT NULL`,
     - `expires_at TIMESTAMPTZ NOT NULL` (`CHECK (expires_at > created_at)`),
     - Index `idx_studio_invites_created_at_id ON tayt_admin.studio_invites (created_at DESC, id DESC)` for deterministic newest-first admin cursor pagination.
  2. `tayt_admin.studio_invite_email_restrictions` (`1:0..1`):
     - `invite_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_invites (id) ON DELETE CASCADE`,
     - `email TEXT NOT NULL` (`CHECK (email = lower(btrim(email)) AND length(email) BETWEEN 3 AND 320 AND position('@' in email) > 1 AND email !~ '[[:space:]\u0000-\u001F\u007F-\u009F\u061C\u200E-\u200F\u2028-\u202E\u2066-\u2069]')`).
  3. `tayt_admin.studio_invite_labels` (`1:0..1`):
     - `invite_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_invites (id) ON DELETE CASCADE`,
     - `label TEXT NOT NULL` (`CHECK (label = btrim(label) AND length(label) BETWEEN 1 AND 255 AND label !~ '[\u0000-\u001F\u007F-\u009F\u061C\u200E-\u200F\u2028-\u202E\u2066-\u2069]')` — enforcing trimmed single-line `< 256` characters).
  4. `tayt_admin.studio_invite_redemptions` (`1:0..1`):
     - `invite_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_invites (id) ON DELETE CASCADE`,
     - `studio_id UUID NOT NULL UNIQUE REFERENCES tayt_user.studios (id) ON DELETE RESTRICT`,
     - `redeemed_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT`,
     - `redeemed_at TIMESTAMPTZ NOT NULL`.
  5. `tayt_admin.studio_invite_revocations` (`1:0..1`):
     - `invite_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_invites (id) ON DELETE CASCADE`,
     - `revoked_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT`,
     - `revoked_at TIMESTAMPTZ NOT NULL`.
  - **Lifecycle exclusivity & retention**: Mutual exclusion between `studio_invite_redemptions` and `studio_invite_revocations` is serialized at transaction time by locking the parent `tayt_admin.studio_invites` row `FOR NO KEY UPDATE` before checking both child tables and inserting into either `studio_invite_redemptions` (during `POST /api/v1/studios`) or `studio_invite_revocations` (during `:revoke`). Rows are retained permanently as an administrative audit log rather than pruned by `AuthExpiredRecordCleanupJob`. All four actor and **Studio** foreign keys (`studio_invites.created_by_user_id`, `studio_invite_redemptions.studio_id`, `studio_invite_redemptions.redeemed_by_user_id`, and `studio_invite_revocations.revoked_by_user_id`) enforce `ON DELETE RESTRICT` so deleting a **User** or **Studio** can never destroy audit history or silently remove a redemption/revocation row and resurrect a redeemed or revoked single-use invite; only the four `invite_id REFERENCES tayt_admin.studio_invites (id)` child foreign keys use `ON DELETE CASCADE`.
- **Rationale**:
  - Storing only `SHA-256` digests (`TokenDigests.sha256(rawToken)`) ensures a database read compromise or backup exposure never yields redeemable invite links (`ADR-0009`, `ADR-0015`).
  - Decomposing optional `restrictedEmail`, `label`, `redemption`, and `revocation` facts into `1:0..1` tables preserves strict 3NF–5NF `NOT NULL` discipline (`ADR-0009`, `ADR-0014`) with zero nullable columns or ad-hoc status-enum drift.
  - Keeping all five tables strictly inside `tayt_admin` with zero `tayt_user` grants guarantees userland SQL queries can never enumerate invite hashes, restricted recipient emails, or private admin labels.
- **Alternatives Considered**:
  - *Single wide `studio_invites` table with nullable `restricted_email`, `label`, `redeemed_at`, `redeemed_studio_id`, `revoked_at` columns*: Rejected because nullable lifecycle/attribute columns violate our repository-wide 3NF–5NF zero-nullable-column schema invariant (`ADR-0009`, `ADR-0014`, `ADR-0017`).
  - *Grant `SELECT` on `studio_invites` to `tayt_user` for `:inspect`*: Rejected because `studio_invites` joins sensitive `restrictedEmail` and admin `label` tables and holds capability digests; routing `:inspect` through `@AdminDatabase` behind its dedicated `tayt.studios.invites.inspect.max-concurrency` bulkhead keeps `tayt_admin` completely opaque to `tayt_user` without letting `:inspect` starve **Instance Admin** invite management.

### Decision 3: Google AIP `/api/v1/studioInvites` Contract, Non-PII `:inspect`, and Atomic Cross-Mode `POST /api/v1/studios` Redemption

- **Choice**:
  - **Configuration & Bulkheads (`StudioProperties` -> `StudioRegistrationSettings` & `ConfigurationStartupGuard`)**:
    - `tayt.studios.registration.mode`: `ADMIN_ONLY` | `INVITE_ONLY` | `SELF_SERVE` (default `ADMIN_ONLY`; `ADMIN_APPROVAL` remains fail-closed at startup).
    - `tayt.studios.registration.invite-ttl`: `Duration` defaulting to `7d` (`PT168H`), validated within `[1m, 90d]` (`Duration.ofMinutes(1)` to `Duration.ofDays(90)`).
    - Split, sum-bounded `@AdminDatabase` bulkheads: `tayt.studios.create.max-concurrency` (`int`, default `1`, `POST /api/v1/studios`), `tayt.studios.invites.max-concurrency` (`int`, default `1`, **Instance Admin** create/list/`:revoke`), and `tayt.studios.invites.inspect.max-concurrency` (`int`, default `1`, user-facing `POST /api/v1/studioInvites:inspect`). Each is validated `>= 1`, and `ConfigurationStartupGuard` enforces `create + invites + invites.inspect < tayt.auth.admin.max-concurrency` (`1 + 1 + 1 = 3 < 4` by default) so user `:inspect` bursts cannot starve **Instance Admin** management and auth traffic always retains `@AdminDatabase` pool headroom.
  - **Google AIP Endpoints (`StudioInviteController` + `StudioController`)**:
    1. `POST /api/v1/studioInvites`:
       - Requires authenticated **Instance Admin** (verified transactionally against `tayt_admin.instance_admins`, returning `403` `ProblemDetail` otherwise).
       - Request `CreateStudioInviteRequest`: optional `restrictedEmail` (trimmed, lowercased, RFC-basic validated; omitted or blank treated as absent) and optional `label` (trimmed single-line `1..255` chars, `< 256`, no control chars; omitted or blank treated as absent).
       - Response `201 Created` (`Location: /api/v1/studioInvites/<uuidv7>`): `CreateStudioInviteResponse { studioInvite: StudioInvite, inviteToken: "<43-char Base64URL>" }`.
    2. `GET /api/v1/studioInvites`:
       - Requires authenticated **Instance Admin** (`403` otherwise).
       - Supports `pageSize` (`1..100`, default `20`) and opaque Base64URL `pageToken` encoding `(created_at, invite_id)` ordered `created_at DESC, id DESC`.
       - Projects `StudioInvite`: `name` (`"studioInvites/<uuidv7>"`), computed `state` (`REDEEMED` if redemption row exists, else `REVOKED` if revocation row exists, else `EXPIRED` if `now >= expires_at`, else `ACTIVE`), optional `restrictedEmail`, optional `label`, `createTime`, `expireTime`, optional `redeemTime`, optional `revokeTime`, optional `redeemedStudio` (`"studios/<public_id>"`), and optional `redeemedStudioAlias`.
    3. `POST /api/v1/studioInvites/{studioInvite}:revoke`:
       - Requires authenticated **Instance Admin** (`403` otherwise) and valid UUIDv7 `{studioInvite}` (`400` on malformed ID, `404` when unknown).
       - Locks `SELECT id FROM tayt_admin.studio_invites WHERE id = ? FOR NO KEY UPDATE`: if a `studio_invite_redemptions` row exists, fails closed with `409` `ProblemDetail`; otherwise `INSERT INTO tayt_admin.studio_invite_revocations ... ON CONFLICT (invite_id) DO NOTHING` and returns `200 OK` with the updated `StudioInvite` (`state: "REVOKED"`).
    4. `POST /api/v1/studioInvites:inspect`:
       - Accessible to any authenticated **User** (including before or after onboarding, though `:frontend` calls it once onboarded; allowing any authenticated **User** keeps the API orthogonal and useful).
       - Request `InspectStudioInviteRequest { inviteToken }`: if `inviteToken` does not match expected Base64URL token syntax (`1..128` printable non-control URL-safe chars; non-43-char Base64URL immediately resolves to `INVALID_TOKEN` without hitting SQL or after syntax check, returning HTTP `200` `{ "status": "INVALID_TOKEN" }` when syntactically non-blank printable string, and `400` only if missing/blank/control-char/oversized JSON schema violation).
       - Computes `SHA-256` and queries `studio_invites` + `1:0..1` child tables + whether the caller owns a verified email matching `restrictedEmail`:
         - Missing row -> `status: "INVALID_TOKEN"`
         - Redemption row present -> `status: "ALREADY_REDEEMED"`
         - Revocation row present -> `status: "REVOKED"`
         - `now >= expires_at` -> `status: "EXPIRED"`
         - `restrictedEmail` present and caller lacks a verified matching email in `tayt_user.user_emails` + `tayt_user.user_email_verifications` -> `status: "EMAIL_MISMATCH"`
         - Otherwise -> `status: "USABLE"` + `expireTime` (`expires_at`).
       - Never returns `restrictedEmail`, `label`, `name`, creator, or redeemer fields.
    5. `POST /api/v1/studios` (`CreateStudioRequest` extended with optional `inviteToken`):
       - Rejects requests supplying **both** `inviteToken` and `ownerEmail` with HTTP `400` `ProblemDetail` (an invite always grants initial **Studio Admin** ownership to the redeeming caller).
       - Inside a single `@AdminDatabase` transaction (`StudioRepository.createStudio`):
         - Locks the acting **User** row `SELECT id FROM tayt_user.users WHERE id = :actorUserId FOR NO KEY UPDATE` and loads `instanceAdmin` + `onboardingCompleted`.
         - **When `inviteToken` is present**:
           - Requires `onboardingCompleted == true` (even for an **Instance Admin** redeeming an invite, or reject any non-onboarded redeemer with `403` without consuming the invite).
           - Locks `SELECT id, expires_at FROM tayt_admin.studio_invites WHERE token_sha256 = :tokenSha256 FOR NO KEY UPDATE`:
             - Absent -> `404` `ProblemDetail` (`Studio invite was not found.`)
             - Redeemed / Revoked / Expired (`now >= expires_at`) -> `409` `ProblemDetail` (distinct safe message for already redeemed, revoked, or expired invite)
             - `restrictedEmail` present and not matched by any verified email of `actorUserId` -> `403` `ProblemDetail` (`This Studio invite is restricted to a different verified email address.`)
           - Authorizes creation regardless of `mode` (`ADMIN_ONLY`, `INVITE_ONLY`, or `SELF_SERVE`) and bypasses `maxOwnedStudiosPerUser`.
           - Inserts `tayt_user.studios`, optional `tayt_user.studio_descriptions`, `tayt_user.studio_admins (studio_id, actorUserId, now)`, and `tayt_admin.studio_invite_redemptions (invite_id, studio_id, actorUserId, now)`. If `studios.alias` hits a unique violation, rolls back the transaction (leaving the invite unredeemed!) and returns `409` `ProblemDetail`.
         - **When `inviteToken` is absent**:
           - Preserves Slice 1 rules, with `INVITE_ONLY` rejecting non-**Instance Admins** with `403` `ProblemDetail` (`Studio creation currently requires an invitation.`) while allowing **Instance Admins** (including optional `ownerEmail` delegation).
- **Rationale**:
  - Aligns cleanly with Google **AIP-122** (non-secret UUIDv7 resource names `studioInvites/{id}`), **AIP-133** (standard `POST /api/v1/studios` creates `Studio` resources and `POST /api/v1/studioInvites` returns the one-time secret), and **AIP-136** (`:revoke` and `:inspect` custom verbs).
  - Locking `tayt_user.users` first and `tayt_admin.studio_invites` second (`users` -> `studio_invites`, and `:revoke` locking only `studio_invites`) establishes a strict global lock order with **zero AB-BA deadlock cycles**.
- **Alternatives Considered**:
  - *Separate `POST /api/v1/studioInvites:redeem` endpoint*: Rejected during exploration because creating a **Studio** belongs on `POST /api/v1/studios` (`201 Created` + `Location: /api/v1/studios/<public_id>`), avoiding duplicate **Studio** creation validation and response logic.
  - *Put raw token in `GET /api/v1/studioInvites/{token}`*: Rejected because it violates **AIP-122** and leaks bearer secrets in URLs and logs.

## Risks / Trade-offs

- **[Risk] Additional `@AdminDatabase` traffic from `/api/v1/studioInvites*` could contend with the 5-connection `tayt_admin` HikariCP pool** -> **Mitigation**: Partition `@AdminDatabase` Studio endpoints across three split, sum-bounded bulkheads—`tayt.studios.create.max-concurrency: 1` (`POST /api/v1/studios`), `tayt.studios.invites.max-concurrency: 1` (**Instance Admin** create/list/`:revoke`), and `tayt.studios.invites.inspect.max-concurrency: 1` (user-facing `POST /api/v1/studioInvites:inspect`)—enforced in `ConfigurationStartupGuard` as `create + invites + invites.inspect < tayt.auth.admin.max-concurrency` (`1 + 1 + 1 = 3 < 4`), keeping `:inspect` bursts isolated from **Instance Admin** management and routine `GET /api/auth/session` and `GET /api/v1/studios*` traffic `100%` on the 10-connection `@Primary` `tayt_user` RLS pool.
- **[Risk] Duplicate **Studio** **Alias** error during redemption could accidentally burn a single-use invite** -> **Mitigation**: Execute invite row locking, **Studio** insertion, and `studio_invite_redemptions` insertion inside one `@AdminDatabase` transaction (`TransactionTemplate`) and roll back on `DuplicateKeyException` before returning HTTP `409`, so the **User** can immediately pick another **Alias** and submit again with the same invite.
- **[Risk] User clicks a restricted invite link while signed into a personal Google account instead of their troupe/work Google account** -> **Mitigation**: `:inspect` returns `EMAIL_MISMATCH` (without leaking the target `restrictedEmail`), and the SolidJS workspace banner offers **"Sign out to switch account"** which preserves `tayt.pendingStudioInviteToken` in `sessionStorage` across logout and subsequent OIDC sign-in within the same tab.
- **[Risk] Raw `inviteToken` accidentally emitted in server logs or exception messages** -> **Mitigation**: Redact `toString()` on `CreateStudioInviteResponse`, `InspectStudioInviteRequest`, `CreateStudioRequest`, and command records (`inviteToken=[REDACTED]`), and log only `StudioInviteId` (`UUIDv7`) and `PublicUserId` / `PublicStudioId` in ECS structured logs.

## Migration Plan

1. **Pre-Launch Flyway Migration (`V6__add_studio_invites.sql`)**: Runs automatically via `:migration` in `docker/server/entrypoint.sh` as DDL owner `tayt` before `:server` launches. Purely additive (`CREATE TABLE` / `CREATE INDEX` / `ALTER TABLE ... ENABLE/FORCE ROW LEVEL SECURITY` / `CREATE POLICY`); existing `V1`–`V5` rows require zero data backfill.
2. **Configuration Compatibility**: Existing YAML files with `mode: ADMIN_ONLY` or `mode: SELF_SERVE` continue working unchanged; operators opt into invite-only onboarding by setting `tayt.studios.registration.mode: INVITE_ONLY` (and optionally tuning `tayt.studios.registration.invite-ttl: 7d`) in `/etc/tayt/tayt.yaml`.
3. **Rollback**: If rolled back prior to `INVITE_ONLY` adoption, Slice 1 traffic continues unaffected because `V6` adds only isolated `tayt_admin.studio_invite*` tables with zero modifications to `V1`–`V5` tables.

## Open Questions

- None. All existing in-force ADRs (`ADR-0001` through `ADR-0009` and `ADR-0011` through `ADR-0017`) remain valid without supersession; one new additive ADR (`ADR-0018`) will record the fragment-preserved, `SHA-256`-hashed `tayt_admin` magic-link invite architecture.

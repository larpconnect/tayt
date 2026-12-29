## Context

**Tayt** (**Skein**) currently implements end-to-end **User** authentication (`ADR-0009`, `ADR-0015`), first-time **User** onboarding and `1:0..1` **Profile** projections (`ADR-0014`), Google AIP `/api/v1` conventions (`ADR-0013`), and layered Spring Boot `4.2` YAML + `configtree` external configuration (`ADR-0016`), but has no multi-tenant **Studio** persistence, no platform-wide **Instance Admin** privilege model, and no policy-governed **Studio** onboarding workflow.

Because full four-mode **Studio** registration (`ADMIN_ONLY`, `INVITE_ONLY`, `ADMIN_APPROVAL`, and `SELF_SERVE`) spans platform operator bootstrap, core **Studio** identity, single-use token invites, and cross-table approval lifecycles, we are delivering the feature in three end-to-end **Steel Wire** slices:
1. **Slice 1 (`add-studio-onboarding-foundation` — this change)**: **Instance Admin** YAML bootstrap (`tayt.admin.bootstrap-emails` -> `tayt_admin.instance_admins`), core 3NF–5NF **Studio** schema (`V5`), non-UUID `[a-z]` kebab-case **Aliases**, `ADMIN_ONLY` (fail-closed default) and `SELF_SERVE` modes with race-free per-**User** ownership quotas, `/api/v1/studios` (`Create`, `List`, `Get` by UUIDv4 `public_id` or **Alias**), `/api/auth/session` capability metadata, SolidJS workspace **Studios** UI, and Cucumber + Testcontainers Chromium/PostgreSQL verification.
2. **Slice 2 (`add-studio-magic-link-invites` — follow-up change)**: `INVITE_ONLY` mode, single-use `SHA-256`-hashed `tayt_admin.studio_invites` (`invite-ttl`, optional `restrictedEmail`, `:revoke`, `1:0..1` redemptions exempt from self-serve quotas, and raw magic-link preservation across OIDC sign-in and **User** onboarding).
3. **Slice 3 (`add-studio-approval-workflow` — follow-up change)**: `ADMIN_APPROVAL` mode, `tayt_admin.studio_requests` (`max-open-requests-per-user`, cross-table **Alias** reservation, `:approve` materializing an active `tayt_user.studios` row, and `:reject` freeing the **Alias**).

Prior repository ADRs reviewed before authoring this design (`ADR-0001` through `ADR-0016`, highest existing sequence number `0016`):
- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`, in force): Enforces Spotless, Checkstyle (`500` file SLOC, `50` method SLOC, `10` cyclomatic complexity, `200` NPath complexity), ErrorProne + NullAway (**Null-Marked**), SpotBugs + FindSecBugs, and JaCoCo (`85%` line / `90%` branch).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`, in force): Centralizes dependencies in `gradle/libs.versions.toml` (**Version Catalog**) constrained via `:parent` and `:bom` **Java Platforms** (this slice requires zero new third-party libraries).
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`, in force): Confines each library module (`:api`, `:database`) to one explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** at its root package (`org.larpconnect.tayt.<module>`), assembled exclusively at `:server`'s **Module Composition Root** (`ServerApplication`).
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`, in force): Requires canonical OpenAPI `3.1` JSON schemas (`openapi.json`), `@NullMarked` Java 25 `record` DTOs, split route-parity checks across `:api` and `:server`, and JSON Schema `2020-12` wire validation.
- `adr/0005-standalone-spring-free-flyway-migration-cli.md` (`accepted`, in force): Executes `V5__add_instance_admins_and_studios.sql` inside the Spring-free `:migration` CLI before `docker/server/entrypoint.sh` scrubs `TAYT_DATABASE_MIGRATION_*` and `exec`s `:server`.
- `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` (`accepted`, in force): Isolates `tayt` (DDL owner), `tayt_admin` (`@AdminDatabase` 5-connection HikariCP pool), and `tayt_user` (`@Primary` 10-connection RLS HikariCP pool).
- `adr/0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md` (`accepted`, in force) and `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md` (`accepted`, in force): Govern `:frontend` OpenAPI TypeScript drift checks (`openapi-typescript`), Caddy **Static Web Tier**, and HAProxy **Front Door Proxy** routing.
- `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md` (`accepted`, in force): Establishes 3NF–5NF `NOT NULL` schema decomposition across `tayt_user` and `tayt_admin`.
- `adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md` (`accepted`, superseded by `ADR-0015`, preserved byte-identical).
- `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md` (`accepted`, in force): Mandates RFC 9562 UUIDv7 internal `id` keys paired with dedicated UUIDv4 `public_id` columns specifically for **Users** and **Studios**, forbidding sequential integers.
- `adr/0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md` (`accepted`, in force): Standardizes single-line ECS JSON logging and `X-Trace-Id` **Correlation ID** headers across all HTTP responses.
- `adr/0013-adopt-google-aip-resource-oriented-http-json-conventions-under-api-v1.md` (`accepted`, in force): Mandates Google AIP resource names (`"studios/<public_id>"`), camelCase fields, cursor pagination (`pageSize`, `pageToken`, `nextPageToken`), and RFC 9457 `ProblemDetail` responses under `/api/v1`.
- `adr/0014-expose-read-only-admin-tables-to-userland-and-decompose-optional-profile-facts.md` (`accepted`, in force): Establishes opt-in `GRANT SELECT ... TO tayt_user` with own-row `FORCE ROW LEVEL SECURITY` on platform-administered `tayt_admin` lifecycle tables and `1:0..1` `NOT NULL` projection tables for optional attributes in `tayt_user`.
- `adr/0015-adopt-spring-security-filter-chain-spa-csrf-and-hashed-admin-storage-spis.md` (`accepted, supersedes ADR-0010`, in force): Governs `:server`'s Spring Security 7 `SecurityFilterChain`, `csrf.spa()` (`XSRF-TOKEN` / `X-XSRF-TOKEN`), and `@AuthenticationPrincipal TaytAuthenticatedPrincipal`.
- `adr/0016-standardize-layered-yaml-configtree-and-explicit-record-configuration-properties.md` (`accepted`, in force): Standardizes layered `application.yaml` / `/etc/tayt/tayt.yaml` / `/run/secrets/tayt/` binding into module-scoped `@EnableConfigurationProperties` Java 25 `record`s with zero `@Value` or `@ConfigurationPropertiesScan`.

### C4 Architecture Views (Strict C4 Notation)

#### Level 2 — C4 Container Diagram (`Tayt` Studio Onboarding Foundation Slice)

```mermaid
flowchart TB
  userActor["User / Prospective Studio Admin
[Person]
Signs in via Google OIDC, completes User onboarding, views Studios, and creates Studios when SELF_SERVE & quota allow"]

  instanceAdminActor["Instance Admin
[Person]
Platform operator whose verified email is bootstrapped via tayt.admin.bootstrap-emails; creates Studios in any mode without quota limits"]

  googleOidc["Google OIDC Provider (or Hermetic OIDC Stub)
[External Software System]
Authenticates Users via OAuth 2.0 Authorization Code + PKCE S256 and issues RS256 ID Tokens"]

  yamlConfig["Instance YAML & Secret Tree (/etc/tayt/tayt.yaml + /run/secrets/tayt/)
[External Configuration Mounts]
Declares tayt.admin.bootstrap-emails, tayt.studios.registration.mode (ADMIN_ONLY | SELF_SERVE), and max-owned-studios-per-user"]

  subgraph taytSystem["Tayt [Software System]"]
    haproxy["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Routes /healthz and /api/* to server:8080, denies /actuator/*, and routes UI assets to frontend:8080"]

    frontendStatic["Static Web Tier (frontend)
[Container: Caddy 2.11 Alpine, non-root & read-only]
Serves compiled SolidJS App shell with Workspace Studios list, policy banner, and Create Studio form"]

    migrationCli["Pre-Launch Migration CLI (:migration)
[Container Process: Standalone Java 25 Flyway CLI]
Applies V1..V5 (adding tayt_admin.instance_admins and tayt_user.studios / studio_descriptions / studio_admins) as role tayt, then scrubs DDL env"]

    serverApp["Tayt Runtime Server (:server)
[Container Process: Java 25 LTS / Spring Boot 4.2]
Reconciles Instance Admins, exposes /api/auth/session capability metadata, and serves /api/v1/studios (Create, List, Get by UUIDv4 or non-UUID Alias)"]

    database["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 + PostGIS 3.7]
Enforces RLS on tayt_user.{studios, studio_descriptions, studio_admins} and own-row SELECT RLS on tayt_admin.instance_admins"]
  end

  userActor -->|"Browses Workspace & submits POST /api/v1/studios with X-XSRF-TOKEN [HTTPS/HTTP]"| haproxy
  instanceAdminActor -->|"Creates Studios in ADMIN_ONLY or SELF_SERVE (optional ownerEmail) [HTTPS/HTTP]"| haproxy
  yamlConfig -.->|"Loaded at startup via spring.config.import"| serverApp
  haproxy -->|"Forwards / and static assets [HTTP :8080]"| frontendStatic
  haproxy -->|"Forwards /healthz and /api/* [HTTP :8080]"| serverApp
  migrationCli -->|"Executes V1..V5 DDL as role tayt [JDBC :5432]"| database
  serverApp -->|"Verifies OIDC discovery, code exchange, & JWKS [HTTPS/HTTP]"| googleOidc
  serverApp -->|"Studio writes & quota locks as tayt_admin; Studio & session reads as tayt_user with RLS [JDBC :5432]"| database
```

#### Level 3 — C4 Component Diagram (`:server`, `:api`, `:database`, and `:common` Studio Onboarding Components)

```mermaid
flowchart TB
  haproxyEdge["Front Door Proxy (haproxy)
[Container: HAProxy 3.4]"]

  pgDb["PostgreSQL 19 Database (database)
[Container: Schemas tayt_admin & tayt_user]"]

  subgraph serverJvm["Runtime Server Process (:server — Spring Boot 4.2 on Java 25 Virtual Threads)"]
    secChain["TaytSecurityConfiguration & SecurityFilterChain
[Component: :server.security]
Authenticates tayt_session cookie -> TaytAuthenticatedPrincipal, enforces csrf.spa() (X-XSRF-TOKEN) & same-origin checks"]

    subgraph apiModule[":api Module (org.larpconnect.tayt.api)"]
      authCtrl["AuthController
[Component: Spring MVC @RestController]
Serves GET /api/auth/session returning user.instanceAdmin & studioRegistration policy/quota summary"]

      studioCtrl["StudioController & StudioInputValidator
[Component: Spring MVC @RestController]
Serves POST /api/v1/studios, GET /api/v1/studios, and GET /api/v1/studios/{studio} (UUIDv4 public_id or non-UUID [a-z] Alias)"]

      studioSpi["StudioService & AuthSessionService SPIs
[Component: @NullMarked Java Interfaces & Record DTOs]
Decouples :api HTTP layer from :server orchestration and :database JDBC"]
    end

    subgraph serverModule[":server Module (org.larpconnect.tayt.server)"]
      studioProps["AdminProperties & StudioProperties -> StudioRegistrationSettings
[Component: @ConfigurationProperties Records]
Binds tayt.admin.bootstrap-emails, tayt.studios.registration.{mode, max-owned-studios-per-user}, tayt.studios.max-concurrency, and tayt.studios.create.max-concurrency"]

      adminBootstrap["InstanceAdminBootstrapService
[Component: Startup & Post-Login Reconciler]
Idempotently grants tayt_admin.instance_admins to verified Users matching tayt.admin.bootstrap-emails at startup and OIDC sign-in"]

      studioSvc["DefaultStudioService & StudioConcurrencyBulkhead
[Component: Application Service]
Enforces completed User onboarding, mode (ADMIN_ONLY vs SELF_SERVE), Instance Admin bypass, ownerEmail lookup, and bulkhead limits"]
    end

    subgraph dbModule[":database Module (org.larpconnect.tayt.database)"]
      adminRepo["InstanceAdminRepository
[Component: Schema-Qualified JdbcClient Repository]
Reconciles tayt_admin.instance_admins on @AdminDatabase; reads own-row instanceAdmin status on @Primary tayt_user RLS"]

      studioRepo["StudioRepository
[Component: Schema-Qualified JdbcClient Repository]
Atomically locks owner user FOR NO KEY UPDATE, checks studio_admins count, and inserts studio + description + studio_admins on @AdminDatabase; lists & resolves by public_id or Alias on @Primary tayt_user RLS"]
    end

    subgraph commonModule[":common Module (org.larpconnect.tayt.common)"]
      studioIds["StudioId (UUIDv7), PublicStudioId (UUIDv4), & StudioAlias
[Component: @Immutable Value Records]
Enforces UUID versions and [a-z]-leading non-UUID kebab-case Alias invariants across layers"]
    end
  end

  haproxyEdge -->|"Forwards /api/auth/session & /api/v1/studios/*"| secChain
  secChain -->|"Dispatches authenticated principal"| authCtrl
  secChain -->|"Dispatches CSRF-verified requests"| studioCtrl
  authCtrl -->|"Calls"| studioSpi
  studioCtrl -->|"Validates StudioAlias / PublicStudioId & calls"| studioSpi
  studioSvc -.->|"Implements"| studioSpi
  studioProps -->|"Configures"| adminBootstrap
  studioProps -->|"Configures"| studioSvc
  adminBootstrap -->|"Reconciles bootstrap emails via"| adminRepo
  studioSvc -->|"Executes reads & quota-locked writes via"| studioRepo
  studioCtrl -->|"Uses"| studioIds
  studioRepo -->|"Uses"| studioIds
  adminRepo -->|"tayt_admin writes & tayt_user RLS SELECT"| pgDb
  studioRepo -->|"tayt_admin quota-locked writes & tayt_user RLS SELECT"| pgDb
```

#### C4 Boundary Notes & Assumptions
- **Container & Module DAG Preservation**: No new runtime containers are introduced. Inside the JVM, `:common` holds pure identifier/value types (`StudioId`, `PublicStudioId`, `StudioAlias`), `:api` and `:database` remain mutually independent sibling libraries beneath `:server`, and `:migration` remains completely Spring-free (`ADR-0003`, `ADR-0005`).
- **Dual-Pool Runtime Boundary**: `POST /api/v1/studios` and **Instance Admin** bootstrap reconciliation execute on the 5-connection `@AdminDatabase` (`tayt_admin`) pool because `tayt_user` is explicitly denied direct writes on `tayt_admin.instance_admins` and `tayt_user.{studios, studio_descriptions, studio_admins}` so mode, onboarding, and quota policies cannot be bypassed in SQL. Conversely, `GET /api/auth/session`, `GET /api/v1/studios`, and `GET /api/v1/studios/{studio}` execute exclusively on the 10-connection `@Primary` (`tayt_user`) RLS pool (`ADR-0006`, `ADR-0014`).
- **Assumptions**: Slice 1 intentionally limits `StudioRegistrationMode` to `ADMIN_ONLY` and `SELF_SERVE` so configuring `INVITE_ONLY` or `ADMIN_APPROVAL` before Slices 2 and 3 land fails closed at startup rather than silently degrading security posture.

## Goals / Non-Goals

**Goals:**
- Define **`Instance Admin`** in `glossary/business.md` and reconcile YAML-configured `tayt.admin.bootstrap-emails` idempotently into `tayt_admin.instance_admins` both at `:server` startup and upon verified Google OIDC sign-in.
- Ship `V5__add_instance_admins_and_studios.sql` establishing normalized 3NF–5NF `NOT NULL` tables (`tayt_admin.instance_admins`, `tayt_user.studios`, `tayt_user.studio_descriptions`, `tayt_user.studio_admins`) with UUIDv7 internal keys, UUIDv4 `public_id` external keys (`ADR-0011`), non-UUID `[a-z]` kebab-case **Aliases**, opt-in read-only `SELECT` on `tayt_admin.instance_admins`, and forced Row-Level Security on all four tables.
- Guarantee `O(1)` syntactic disambiguation between UUIDv4 `public_id` values and **Studio** **Aliases** by requiring every **Alias** to start with `[a-z]`, follow lowercase kebab-case (`3..63` chars), exclude reserved route tokens, and explicitly reject `8-4-4-4-12` and `32`-hex UUID shapes across PostgreSQL, OpenAPI `3.1`, Java (`StudioAlias`), and TypeScript.
- Enforce `ADMIN_ONLY` (fail-closed default) and `SELF_SERVE` registration modes, completed **User** onboarding (`onboardingCompleted = true`), race-free per-**User** ownership quotas (`tayt.studios.registration.max-owned-studios-per-user: 3` via `SELECT ... FOR NO KEY UPDATE`), and **Instance Admin** exemptions + optional `ownerEmail` assignment on `POST /api/v1/studios`.
- Expose cursor-paginated `GET /api/v1/studios` (`mine`, `pageSize`, `pageToken`) and dual-identifier `GET /api/v1/studios/{studio}` (by UUIDv4 `public_id` or **Alias**) on `@Primary` `tayt_user` RLS, plus `user.instanceAdmin` and `studioRegistration` capability metadata on `GET /api/auth/session`.
- Deliver an accessible SolidJS workspace **Studios** experience (`:frontend`) and full Cucumber + Testcontainers PostgreSQL RLS, HTTP wire-validation, and headless Chromium acceptance coverage (`:integration`).

**Non-Goals:**
- `INVITE_ONLY` magic-link invite generation, `SHA-256` token storage, and single-use invite redemption (deferred to **Slice 2: `add-studio-magic-link-invites`**).
- `ADMIN_APPROVAL` request submission, cross-table pending **Alias** reservation, and `:approve` / `:reject` review workflows (deferred to **Slice 3: `add-studio-approval-workflow`**).
- Post-onboarding **Studio** settings editing (`PATCH /api/v1/studios/{studio}`), **Studio** deletion/archival, multi-admin co-owner invitation/removal UI, **Superuser** role delegation, and **Event** / **Schedule** management.
- Unauthenticated public **Studio** directory browsing (in Slice 1, `/api/v1/studios*` requires an authenticated session so `tayt_user` RLS fails closed to zero rows whenever `tayt.current_user_id` is unset).

## Decisions

### Decision 1: Persist Platform Privilege in `tayt_admin.instance_admins` Reconciled from `tayt.admin.bootstrap-emails` with Own-Row `tayt_user` RLS `SELECT`

- **Choice**: Create `tayt_admin.instance_admins (user_id UUID PRIMARY KEY REFERENCES tayt_user.users (id) ON DELETE CASCADE, granted_at TIMESTAMPTZ NOT NULL)` in `V5`. Bind `tayt.admin.bootstrap-emails` (default `[]`, normalized via `trim().toLowerCase(Locale.ROOT)` and validated for basic email syntax and absence of control characters) in `:server` via `@EnableConfigurationProperties(AdminProperties.class)` (`ADR-0016`). Reconcile bootstrap emails additively (`INSERT INTO tayt_admin.instance_admins ... ON CONFLICT (user_id) DO NOTHING` joining `tayt_user.user_emails` + `tayt_user.user_email_verifications`):
  1. Once during `:server` startup (`ApplicationRunner` / startup reconciler, tolerating lazy-pool startup when PostgreSQL is temporarily unreachable by logging a structured warning and relying on per-login reconciliation once reachable, or executing cleanly whenever the database is up), and
  2. Atomically inside OIDC login TX 2 (the post-verification user provisioning and session persistence transaction) under one `@AdminDatabase` bulkhead permit, joining `tayt_user.user_emails` + `tayt_user.user_email_verifications` whenever the authenticated **User**'s verified email belongs to the configured bootstrap set.
  Follow `ADR-0014` by granting `GRANT SELECT ON TABLE tayt_admin.instance_admins TO tayt_user` paired with `ENABLE` + `FORCE ROW LEVEL SECURITY` (`USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid)`).
- **Rationale**:
  - Keeping `instance_admins` as a normalized relational fact table rather than checking an in-memory YAML email list on every request decouples runtime authorization from mutable email strings, gives future Slice 2/3 tables (`studio_invites.created_by_user_id`, `studio_requests.decided_by_user_id`) and audit queries a relational anchor, and allows future UI-managed **Instance Admin** grants without changing authorization queries.
  - Additive reconciliation (`ON CONFLICT DO NOTHING`) ensures removing an email from `bootstrap-emails` does not unexpectedly brick an operator mid-session while keeping startup and first-login bootstrap deterministic for fresh deployments and `:integration` Compose tests. Revoking an **Instance Admin** grant therefore requires removing the address from `tayt.admin.bootstrap-emails` and explicitly deleting the row from `tayt_admin.instance_admins`.
  - Own-row `SELECT` RLS on `tayt_admin.instance_admins` lets `GET /api/auth/session` read `instanceAdmin` alongside `user_onboarding_completions` in a single `@Primary` `tayt_user` RLS transaction without touching the 5-connection `@AdminDatabase` pool on every browser load, while preventing any **User** from enumerating which accounts hold **Instance Admin** privileges.
- **Alternatives Considered**:
  - *Evaluate `bootstrap-emails` purely in memory against `primaryEmail`*: Rejected because it couples authorization to email strings rather than `UserId`, complicates future database-managed **Instance Admin** grants/revocations, and requires extra email lookups on non-profile endpoints.
  - *Auto-delete `instance_admins` rows absent from `bootstrap-emails` at startup*: Rejected because `bootstrap-emails` is a bootstrap seed list, and destructive startup sync would wipe any future administratively granted **Instance Admins** if omitted from YAML.

### Decision 2: Decompose 3NF–5NF Studio Tables in `tayt_user` with Directory-Readable Studio Cards, Non-Recursive Own-Row `studio_admins` RLS, and Non-UUID `[a-z]` Kebab Aliases

- **Choice**: Create three `NOT NULL` 3NF–5NF tables in `tayt_user` in `V5__add_instance_admins_and_studios.sql`:
  1. `tayt_user.studios`:
     - `id UUID PRIMARY KEY` (`CHECK (uuid_extract_version(id) = 7)`),
     - `public_id UUID NOT NULL UNIQUE` (`CHECK (uuid_extract_version(public_id) = 4)`),
     - `display_name TEXT NOT NULL` (`CHECK (display_name = btrim(display_name) AND length(display_name) BETWEEN 1 AND 120 AND display_name !~ '[[:cntrl:]]')`),
     - `alias TEXT NOT NULL UNIQUE` enforcing:
       - Length `3..63` characters,
       - Leading `[a-z]` lowercase kebab-case (`alias ~ '^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$'`),
       - Reserved route-token exclusion (`alias NOT IN ('admin', 'api', 'auth', 'healthz', 'login', 'logout', 'me', 'new', 'pronoun-presets', 'pronounpresets', 'session', 'studio-invites', 'studio-requests', 'studios', 'users', 'well-known')`), and
       - Explicit non-UUID shape exclusion (`alias !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'` AND `alias !~ '^[0-9a-f]{32}$'`),
     - `created_at TIMESTAMPTZ NOT NULL`, `updated_at TIMESTAMPTZ NOT NULL` (`CHECK (updated_at >= created_at)`).
  2. `tayt_user.studio_descriptions` (`1:0..1` optional projection per `ADR-0014`, avoiding nullable text columns on `studios`):
     - `studio_id UUID PRIMARY KEY REFERENCES tayt_user.studios (id) ON DELETE CASCADE`,
     - `description TEXT NOT NULL` (`CHECK (btrim(description) <> '' AND length(description) <= 2000 AND description !~ '[\x00-\x08\x0B\x0C\x0E-\x1F\x7F]' AND position(chr(13) in description) = 0)`),
     - `updated_at TIMESTAMPTZ NOT NULL`.
  3. `tayt_user.studio_admins`:
     - `studio_id UUID NOT NULL REFERENCES tayt_user.studios (id) ON DELETE CASCADE`,
     - `user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE CASCADE`,
     - `granted_at TIMESTAMPTZ NOT NULL`,
     - `PRIMARY KEY (studio_id, user_id)` plus an index on `(user_id, studio_id)` for fast per-**User** quota counting and `mine=true` joins.
  - **Privilege & RLS posture**:
    - Explicitly `REVOKE INSERT, UPDATE, DELETE ON TABLE tayt_user.studios, tayt_user.studio_descriptions, tayt_user.studio_admins FROM tayt_user;` so `tayt_user` cannot bypass registration mode or quota enforcement via direct DML (matching `V2`'s read-only userland identity tables).
    - Enable and `FORCE ROW LEVEL SECURITY` on all three tables:
      - `tayt_user.studios` and `tayt_user.studio_descriptions`: `FOR SELECT TO tayt_user USING (nullif(current_setting('tayt.current_user_id', true), '')::uuid IS NOT NULL)` — active **Studios** are directory-readable by any authenticated **User** transaction while failing closed to zero rows whenever `tayt.current_user_id` is unset and failing closed with a cast error on malformed non-UUID session values (matching `instance_admins` and `studio_admins` RLS parity).
      - `tayt_user.studio_admins`: `FOR SELECT TO tayt_user USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid)` — own-row visibility only.
- **Rationale**:
  - **Avoiding PostgreSQL self-referential RLS recursion**: A naive policy on `tayt_user.studio_admins` that queries `EXISTS (SELECT 1 FROM tayt_user.studio_admins ...)` triggers PostgreSQL's `infinite recursion detected in policy for relation "studio_admins"` error under `FORCE ROW LEVEL SECURITY`. Using own-row `user_id = current_user_id` requires zero subqueries, guarantees zero recursion, prevents outsiders from enumerating who owns a **Studio**, and cleanly supports every Slice 1 query (`ownedStudioCount`, `mine=true`, and `viewerIsStudioAdmin` via `LEFT JOIN tayt_user.studio_admins sa ON sa.studio_id = s.id`). When multi-admin staff roster management arrives in a future slice, co-admin visibility can be added cleanly via a `tayt`-owned `SECURITY DEFINER` (`SET search_path = pg_catalog`) helper function without altering Slice 1's table layout.
  - **Unambiguous non-UUID `[a-z]` kebab-case Alias**: Even with leading `[a-z]`, roughly `6/16` (`a`–`f`) of random lowercase UUIDs begin with a letter (`a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d`) and would match generic kebab-case! Explicitly banning `8-4-4-4-12` and `32`-hex UUID shapes in `StudioAlias`, OpenAPI `3.1` (`not` schema), PostgreSQL `CHECK`, and TypeScript guarantees disjoint identifier sets: any valid UUIDv4 `public_id` is *never* a valid `StudioAlias`, and any valid `StudioAlias` is *never* UUID-shaped. `GET /api/v1/studios/{studio}` therefore classifies `{studio}` deterministically with zero dual-probe ambiguity or shadowing risk.
- **Alternatives Considered**:
  - *Allow digits at the start of `alias` or rely on query fallback ("try UUID first, then alias")*: Rejected per explicit product requirement—banning leading digits and UUID shapes makes UUIDs visually and programmatically unmistakable at a glance and prevents a malicious **Alias** from ever impersonating another **Studio**'s UUID.
  - *Store `studios` in `tayt_admin`*: Rejected because **Studios** are core user-visible multi-tenant domain entities (`ADR-0006`, `ADR-0009`) that future `tayt_user` tables (**Events**, **Venues**, **Registrations**) will reference directly via foreign keys inside `tayt_user`.

### Decision 3: Enforce Modes, Completed Onboarding, Race-Free Ownership Quotas, and Google AIP `/api/v1/studios` Contracts

- **Choice**:
  - **Configuration (`StudioProperties` -> `StudioRegistrationSettings`)**: Registered on `ServerApplication` via `@EnableConfigurationProperties({HealthProperties.class, GoogleOidcProperties.class, AdminProperties.class, StudioProperties.class})`:
    - `tayt.studios.registration.mode`: Java enum `StudioRegistrationMode { ADMIN_ONLY, SELF_SERVE }` defaulting to `ADMIN_ONLY`. Setting any unknown or not-yet-implemented value fails context startup immediately.
    - `tayt.studios.registration.max-owned-studios-per-user`: positive `int` defaulting to `3` (`>= 1`).
    - `tayt.studios.max-concurrency`: positive `int` defaulting to `3` (`>= 1`), backing a shared `Semaphore` bulkhead across `GET /api/v1/studios*` reads on the 10-connection `@Primary` `tayt_user` pool.
    - `tayt.studios.create.max-concurrency`: positive `int` defaulting to `2` (`>= 1`, strictly `< tayt.auth.admin.max-concurrency`), backing a dedicated `Semaphore` bulkhead on `POST /api/v1/studios` so bursty writes fail closed with HTTP `503` `ProblemDetail` while reserving `@AdminDatabase` headroom for session lookups, logins, and logouts on the 5-connection `tayt_admin` pool.
  - **Authorization & Race-Free Quota Transaction (`POST /api/v1/studios`)**:
    1. Validate request JSON against closed OpenAPI/DTO constraints: trimmed single-line `displayName` (`1..120` chars), valid `StudioAlias` `alias` (`3..63` chars), optional `description` (`<= 2000` normalized chars, omitted/blank treated as absent `1:0..1` projection), and optional `ownerEmail`.
    2. Inside a single `@AdminDatabase` (`tayt_admin`) transaction:
       - Lock the acting **User** row (`SELECT id FROM tayt_user.users WHERE id = ? FOR NO KEY UPDATE`) and read the actor's `tayt_admin.instance_admins` and `tayt_admin.user_onboarding_completions` presence in the same transaction (eliminating TOCTOU races).
       - If actor is **not** an **Instance Admin**:
         - Reject with `403` `ProblemDetail` if `ownerEmail` is present (non-null/non-blank).
         - Reject with `403` `ProblemDetail` if `onboardingCompleted` is `false`.
         - Reject with `403` `ProblemDetail` if `mode != SELF_SERVE`.
         - Count `SELECT COUNT(*) FROM tayt_user.studio_admins WHERE user_id = :actorUserId`; if `count >= maxOwnedStudiosPerUser`, reject with `409` `ProblemDetail` (`reason: quota_exceeded` / descriptive detail).
         - Set `initialOwnerUserId = actorUserId`.
       - If actor **is** an **Instance Admin**:
         - Permitted in both `ADMIN_ONLY` and `SELF_SERVE` modes and exempt from `maxOwnedStudiosPerUser` (even if `onboardingCompleted` is `false`, or after onboarding—though when `ownerEmail` is omitted, `initialOwnerUserId = actorUserId`).
         - When `ownerEmail` is provided (normalized lowercase), resolve `user_id` via `tayt_user.user_emails` joined with `tayt_user.user_email_verifications`; if not found, fail closed with `404` `ProblemDetail`.
       - Insert `tayt_user.studios` (fresh UUIDv7 `StudioId` + UUIDv4 `PublicStudioId`), optional `tayt_user.studio_descriptions` (when `description` is non-blank), and `tayt_user.studio_admins (studio_id, initialOwnerUserId, now)`. Map unique constraint violations on `studios.alias` to HTTP `409` `ProblemDetail` without leaking SQL constraint names.
    3. Return HTTP `201 Created` with `Location: /api/v1/studios/<public_id>` and the created `Studio` representation (`viewerIsStudioAdmin = initialOwnerUserId.equals(actorUserId)`).
  - **Google AIP `/api/v1/studios` & `/api/auth/session` Wire Shapes**:
    - `Studio` resource (`additionalProperties: false`):
      - `name`: `"studios/<uuidv4>"`
      - `alias`: `"<kebab-alias>"`
      - `displayName`: `"..."`
      - `description`: optional string (omitted when no `studio_descriptions` row exists, matching `ProfileResponse` `pronouns`/`background` convention)
      - `viewerIsStudioAdmin`: `boolean`
      - `createTime`: RFC 3339 UTC timestamp
      - `updateTime`: RFC 3339 UTC timestamp
    - `GET /api/v1/studios`: query parameters `mine` (`boolean`, default `false`), `pageSize` (`1..100`, default `20`), and opaque Base64URL cursor `pageToken` ordered deterministically by `(created_at ASC, public_id ASC)`. Returns `{ "studios": [...], "nextPageToken": "..." }` (empty string when no further pages exist, matching `ListPronounPresetsResponse` in `openapi.json`).
    - `GET /api/v1/studios/{studio}`: parses `{studio}` via a sealed `StudioResourceTarget` (`ByPublicId(PublicStudioId)` | `ByAlias(StudioAlias)`); any path segment that is neither a valid lowercase UUIDv4 nor a valid `StudioAlias` (for example, a UUIDv7 or uppercase/malformed token) fails fast at input validation with `400` `ProblemDetail`, while an unfound valid target returns `404` `ProblemDetail`.
    - `GET /api/auth/session` (`AuthSessionResponse.Authenticated`): adds `boolean instanceAdmin` on `AuthenticatedUserResponse` and `StudioRegistrationPolicyResponse studioRegistration` (`mode`, `maxOwnedStudiosPerUser`, `ownedStudioCount`, `canCreateStudio`) on `AuthSessionResponse.Authenticated`.
- **Rationale**:
  - Locking `tayt_user.users` with `SELECT id FROM tayt_user.users WHERE id = ? FOR NO KEY UPDATE` before counting `tayt_user.studio_admins` guarantees strict per-**User** self-serve quota serialization without taking a table-wide lock, while remaining compatible with PostgreSQL `FOR KEY SHARE` foreign-key checks and preventing AB-BA deadlocks during concurrent **Instance Admin** `ownerEmail` delegations.
  - Keying `GET /api/v1/studios` pagination by `(created_at ASC, public_id ASC)` inside the Base64URL `pageToken` provides deterministic chronological ordering while guaranteeing that zero internal UUIDv7 `studios.id` bytes ever leave the server, even inside encoded cursor tokens (`ADR-0011`).
- **Alternatives Considered**:
  - *Enforce quota via database trigger on `tayt_user.studio_admins`*: Rejected because **Instance Admins** (and future Slice 2 invite redemptions) are exempt from the self-serve quota, so policy belongs in the application transaction under a row-level `FOR NO KEY UPDATE` lock rather than a hardcoded SQL trigger.
  - *Encode internal UUIDv7 `studios.id` inside `pageToken`*: Rejected in favor of `(created_at, public_id)` keyset cursor pagination so internal UUIDv7 primary keys never cross the process boundary even in encoded tokens (`ADR-0011`).

### Decision 4: Deliver Mode- and Quota-Aware Workspace Studios UI in `:frontend` with Live Non-UUID `[a-z]` Alias Generation

- **Choice**:
  - Regenerate `frontend/src/api/openapi.d.ts` from `:api`'s `openapi.json` (`ADR-0007`) and extend `SignedInWorkspaceCard` (decomposing focused subcomponents so every file stays well below `500` SLOC) with a **Studios** card:
    - Fetches `GET /api/v1/studios?mine=true` on mount when `onboardingCompleted: true`.
    - Displays an **"Instance Admin"** badge when `session.user.instanceAdmin` is `true`, lists the **User**'s owned **Studios** (`displayName`, `@alias` / `alias` slug, optional `description`), and shows active quota/mode status (e.g., `1 of 3 studios used` in `SELF_SERVE`, or policy notice when `ADMIN_ONLY` disables self-serve creation).
    - When `session.studioRegistration.canCreateStudio` is `true`, renders a **"Create studio"** action opening an accessible form with:
      - **Studio name** (`displayName`, `1..120` chars),
      - **Studio alias** (`alias`, auto-derived from `displayName` until manually edited by stripping diacritics/punctuation to kebab-case, stripping leading digits/hyphens—or prefixing/leaving blank for user input if no `[a-z]` letter exists yet—and validating `[a-z]` start, `3..63` length, reserved-token exclusion, and non-UUID shape client-side before `POST /api/v1/studios`),
      - Optional **Description** (`<= 2000` chars), and
      - Optional **Initial owner email** (`ownerEmail`, rendered exclusively when `session.user.instanceAdmin` is `true`).
    - On `201 Created`, prepends/refreshes the **Studios** list and refreshes `/api/auth/session` so `ownedStudioCount` and `canCreateStudio` immediately reflect the new total.
- **Rationale**:
  - Driving UI affordances directly from `GET /api/auth/session`'s `studioRegistration` policy block avoids duplicating server configuration in frontend builds and keeps `ADMIN_ONLY`, quota-exhausted `SELF_SERVE`, and **Instance Admin** override states consistent without extra round-trips.
  - Keeping components modular preserves readability, strict CSP compliance (zero inline scripts/styles), and high Vitest unit coverage.
- **Alternatives Considered**:
  - *Separate client-side SPA router path (`/studios/new`) requiring Caddy history-API fallback*: Rejected for Slice 1 because `ADR-0008` intentionally configures Caddy to return HTTP `404` on unmapped paths rather than rewriting unknown paths to `index.html`; hosting **Studios** inside the signed-in `/` workspace shell works seamlessly with `ADR-0008`'s strict static routing today.

## Risks / Trade-offs

- **[Risk] Concurrent `POST /api/v1/studios` requests by the same User bypass `max-owned-studios-per-user` under `READ COMMITTED`** -> **Mitigation**: Acquire `SELECT id FROM tayt_user.users WHERE id = ? FOR NO KEY UPDATE` on `@AdminDatabase` before counting `tayt_user.studio_admins` inside the same transaction (remaining compatible with PostgreSQL `FOR KEY SHARE` FK checks and preventing AB-BA deadlocks during concurrent **Instance Admin** `ownerEmail` delegations), and verify concurrent race behavior in unit/integration tests.
- **[Risk] Leading `[a-f]` lowercase UUIDs pass naive `[a-z]` kebab-case regexes and collide with `{studio}` UUIDv4 path resolution** -> **Mitigation**: Enforce explicit negative regex assertions rejecting `8-4-4-4-12` and `32`-hex UUID shapes across PostgreSQL `CHECK` constraints, OpenAPI `3.1` JSON Schema (`not`), `:common`'s `StudioAlias`, and `:frontend` client validation.
- **[Risk] PostgreSQL `infinite recursion detected in policy for relation "studio_admins"` if `studio_admins` RLS queries `studio_admins` directly** -> **Mitigation**: Scope `tayt_user.studio_admins` forced RLS in `V5` strictly to own-row `USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid)` with zero self-join subqueries, and verify non-recursive execution as role `tayt_user` in `:migration` and `:integration` tests.
- **[Risk] `@AdminDatabase` 5-connection pool exhaustion under bursty `POST /api/v1/studios` traffic** -> **Mitigation**: Gate `POST /api/v1/studios` behind a dedicated bulkhead (`tayt.studios.create.max-concurrency: 2`, strictly `< tayt.auth.admin.max-concurrency`, failing closed with HTTP `503` `ProblemDetail` while reserving `@AdminDatabase` headroom for session lookups, logins, and logouts) and keep all `GET /api/auth/session` and `GET /api/v1/studios*` reads on the 10-connection `@Primary` `tayt_user` RLS pool behind `tayt.studios.max-concurrency: 3`.
- **[Risk] Startup `InstanceAdminBootstrapService` fails process boot when PostgreSQL is temporarily down despite lazy HikariCP pools (`ADR-0006`)** -> **Mitigation**: Catch connectivity exceptions during the startup-only reconciliation pass (logging a structured ECS warning without aborting context startup while `/healthz` reports `500 DOWN`), and reconcile matching `bootstrap-emails` deterministically inside every OIDC sign-in transaction once PostgreSQL is reachable.

## Migration Plan

1. **Database Migration (`V5__add_instance_admins_and_studios.sql`)**:
   - Applied automatically by the pre-launch `:migration` CLI (`docker/server/entrypoint.sh`) as role `tayt` before `:server` starts (`ADR-0005`).
   - Purely additive DDL creating `tayt_admin.instance_admins`, `tayt_user.studios`, `tayt_user.studio_descriptions`, and `tayt_user.studio_admins` with indexes, `CHECK` constraints, explicit `GRANT`/`REVOKE` statements, and `ENABLE` + `FORCE ROW LEVEL SECURITY` policies. Zero existing rows in `V1`–`V4` tables are mutated.
2. **Configuration Rollout (`application.yaml` & `/etc/tayt/tayt.yaml`)**:
   - `classpath:application.yaml` ships safe fail-closed defaults (`tayt.admin.bootstrap-emails: []`, `tayt.studios.registration.mode: ADMIN_ONLY`, `tayt.studios.registration.max-owned-studios-per-user: 3`, `tayt.studios.max-concurrency: 3`, `tayt.studios.create.max-concurrency: 2`) so existing deployments boot with zero mandatory config edits and disallow arbitrary self-serve **Studio** creation until an operator opts into `bootstrap-emails` and/or `SELF_SERVE`.
3. **Rollback Strategy**:
   - Pre-beta rollbacks redeploy the prior container image; if rolling back across `V5` on a disposable pre-beta environment, drop the four additive `V5` tables (`tayt_user.studio_admins`, `tayt_user.studio_descriptions`, `tayt_user.studios`, `tayt_admin.instance_admins`) and remove the `V5` row from `tayt.flyway_schema_history`.

## Open Questions

- No in-force ADRs (`ADR-0001` through `ADR-0009` and `ADR-0011` through `ADR-0016`) conflict with this design or require supersession; `ADR-0011` (UUIDv7 internal + UUIDv4 `public_id` for **Users** and **Studios**), `ADR-0013` (Google AIP `/api/v1`), `ADR-0014` (read-only `tayt_admin` RLS exposure + `1:0..1` `tayt_user` projections), and `ADR-0016` (layered YAML + explicit `@EnableConfigurationProperties` `record`s) compose directly into this slice.
- One new additive architectural decision (`ADR-0017`, status `"accepted"`) captures the durable cross-slice schema, RLS, **Instance Admin** bootstrap, concurrency bulkhead, and non-UUID `[a-z]` kebab-case **Studio** **Alias** invariants shared across Slices 1, 2, and 3.

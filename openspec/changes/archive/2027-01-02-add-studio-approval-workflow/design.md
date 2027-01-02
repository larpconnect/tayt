## Context

**Tayt** (**Skein**) completed the first two **Steel Wire** slices of multi-mode **Studio** onboarding:
- **Slice 1 (`add-studio-onboarding-foundation`, `ADR-0017`)**: YAML-bootstrapped **Instance Admin** grants (`tayt_admin.instance_admins`), 3NF–5NF **Studio** persistence (`tayt_user.{studios, studio_descriptions, studio_admins}`), disjoint `[a-z]`-leading non-UUID kebab-case **Aliases**, and `ADMIN_ONLY` / `SELF_SERVE` registration modes with race-free `SELECT ... FOR NO KEY UPDATE` per-**User** ownership quotas.
- **Slice 2 (`add-studio-magic-link-invites`, `ADR-0018`)**: `INVITE_ONLY` registration mode, single-use `/#invite=<token>` magic-link handoff via tab-scoped `sessionStorage`, `SHA-256`-hashed `tayt_admin.studio_invite*` tables with `ON DELETE RESTRICT` actor/**Studio** audit foreign keys, and split sum-bounded `@AdminDatabase` bulkheads (`create: 1`, `invites: 1`, `invites.inspect: 1` `< tayt.auth.admin.max-concurrency: 4`).

Slice 3 (`add-studio-approval-workflow`) delivers the fourth and final planned **Studio** registration mode—`ADMIN_APPROVAL`—end-to-end: onboarded **Users** submit bounded **Studio** requests (`tayt.studios.registration.max-open-requests-per-user: 1` and `ownedStudioCount + openRequestCount < maxOwnedStudiosPerUser`) with an optional requester-to-admin `requestNote`, reserve their chosen **Alias** immediately across both active **Studios** and other `PENDING` requests, can `:cancel` their own `PENDING` request to release the **Alias** and open-request slot, and allow **Instance Admins** to `:approve` (unconditionally materializing a live **Studio** in `tayt_user.studios`) or `:reject` with separate requester-visible (`sharedReason`) and admin-only (`privateReason`) moderation notes while physically hiding moderator identities and private notes from userland SQL.

Prior repository ADRs reviewed before authoring this design (`ADR-0001` through `ADR-0018`, highest existing sequence number `0018`):
- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`, in force): Enforces Spotless, Checkstyle (`500` file SLOC, `50` method SLOC, `10` cyclomatic complexity, `200` NPath complexity), ErrorProne + NullAway (**Null-Marked**), SpotBugs + FindSecBugs, and JaCoCo (`85%` line / `90%` branch).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`, in force): Centralizes third-party dependency versions in `gradle/libs.versions.toml` (**Version Catalog**) constrained via `:parent` and `:bom` **Java Platforms** (this slice requires zero new third-party dependencies).
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`, in force): Confines each library module (`:api`, `:database`) to one explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** at its root package (`org.larpconnect.tayt.<module>`), assembled exclusively at `:server`'s **Module Composition Root** (`ServerApplication`).
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`, in force): Mandates canonical OpenAPI `3.1` JSON schemas (`openapi.json`), `@NullMarked` Java 25 `record` DTOs, split route-parity checks across `:api` and `:server`, and JSON Schema `2020-12` wire validation.
- `adr/0005-standalone-spring-free-flyway-migration-cli.md` (`accepted`, in force): Executes `V7__add_studio_requests.sql` inside the Spring-free `:migration` CLI before `docker/server/entrypoint.sh` scrubs `TAYT_DATABASE_MIGRATION_*` and `exec`s `:server`.
- `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` (`accepted`, in force): Isolates `tayt` (DDL owner), `tayt_admin` (`@AdminDatabase` HikariCP pool), and `tayt_user` (`@Primary` 10-connection RLS HikariCP pool).
- `adr/0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md` (`accepted`, in force) and `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md` (`accepted`, in force): Govern `:frontend` OpenAPI TypeScript drift checks, Caddy **Static Web Tier** (`404` on unmapped paths without SPA `index.html` fallback), and HAProxy **Front Door Proxy** split routing.
- `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md` (`accepted`, in force): Establishes 3NF–5NF `NOT NULL` schema decomposition and forced Row-Level Security across `tayt_user` and `tayt_admin`.
- `adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md` (`accepted`, superseded by `ADR-0015`, preserved byte-identical).
- `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md` (`accepted`, in force): Mandates RFC 9562 UUIDv7 internal/entity identifiers by default (including `StudioRequestId`), reserving dedicated UUIDv4 `public_id` columns specifically for **Users** and **Studios**, and forbids sequential IDs.
- `adr/0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md` (`accepted`, in force): Standardizes single-line ECS JSON logging and `X-Trace-Id` **Correlation ID** headers.
- `adr/0013-adopt-google-aip-resource-oriented-http-json-conventions-under-api-v1.md` (`accepted`, in force): Mandates Google AIP resource names (`"studioRequests/<uuidv7>"`, `"studios/<uuidv4>"`, `"users/<uuidv4>"`), camelCase fields, `:customVerb` actions (`:cancel`, `:approve`, `:reject`), cursor pagination (`pageSize`, `pageToken`, `nextPageToken`), and RFC 9457 `ProblemDetail` responses under `/api/v1`.
- `adr/0014-expose-read-only-admin-tables-to-userland-and-decompose-optional-profile-facts.md` (`accepted`, in force): Establishes opt-in `GRANT SELECT ... TO tayt_user` on `tayt_admin` lifecycle tables when needed on userland reads and `1:0..1` `NOT NULL` projection tables for optional attributes.
- `adr/0015-adopt-spring-security-filter-chain-spa-csrf-and-hashed-admin-storage-spis.md` (`accepted, supersedes ADR-0010`, in force): Governs `:server`'s Spring Security 7 `SecurityFilterChain`, `csrf.spa()` (`XSRF-TOKEN` / `X-XSRF-TOKEN`), and `@AuthenticationPrincipal TaytAuthenticatedPrincipal`.
- `adr/0016-standardize-layered-yaml-configtree-and-explicit-record-configuration-properties.md` (`accepted`, in force): Standardizes layered `application.yaml` / `/etc/tayt/tayt.yaml` / `/run/secrets/tayt/` binding into module-scoped `@EnableConfigurationProperties` Java 25 `record`s without `@Value` or `@ConfigurationPropertiesScan`.
- `adr/0017-partition-instance-admins-and-directory-readable-studios-with-non-uuid-aliases.md` (`accepted`, in force): Governs `tayt_admin.instance_admins`, `tayt_user.{studios, studio_descriptions, studio_admins}`, disjoint `[a-z]` non-UUID **Aliases**, and `@AdminDatabase` `SELECT ... FOR NO KEY UPDATE` per-**User** ownership quota serialization.
- `adr/0018-deliver-studio-magic-link-invites-via-fragment-tokens-and-hashed-admin-storage.md` (`accepted`, in force): Governs `/#invite=<token>` magic-link handoff, `tayt_admin.studio_invite*` tables with `ON DELETE RESTRICT` audit FKs, cross-mode `POST /api/v1/studios` `inviteToken` redemption, and split sum-bounded `@AdminDatabase` bulkheads.

### C4 Architecture Views (Strict C4 Notation)

#### Level 2 — C4 Container Diagram (`Tayt` Studio Approval Workflow Slice)

```mermaid
flowchart TB
  requesterActor["Onboarded User (Prospective Studio Admin)
[Person]
Submits Studio requests (with optional note to admins) in ADMIN_APPROVAL mode, tracks status/shared rejection feedback, or cancels a pending request"]

  instanceAdminActor["Instance Admin
[Person]
Reviews the global Studio request queue, approves requests into live Studios, or rejects requests with separate shared and private reasons"]

  yamlConfig["Instance YAML & Secret Tree (/etc/tayt/tayt.yaml + /run/secrets/tayt/)
[External Configuration Mounts]
Declares tayt.studios.registration.mode (ADMIN_APPROVAL), max-open-requests-per-user (1), admin.max-pool-size (6), auth.admin.max-concurrency (5), and sum-bounded bulkheads"]

  subgraph taytSystem["Tayt [Software System]"]
    haproxy["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Routes /healthz and /api/* to server:8080 and GET / and static assets to frontend:8080"]

    frontendStatic["Static Web Tier (frontend)
[Container: Caddy 2.11 Alpine, non-root & read-only]
Serves compiled SolidJS App with requester Request-a-Studio + Your-Requests cards and Instance Admin moderation queue"]

    migrationCli["Pre-Launch Migration CLI (:migration)
[Container Process: Standalone Java 25 Flyway CLI]
Applies V1..V7 (adding 3NF-5NF tayt_admin.reserved_studio_aliases + 11 dual-visibility studio_request* tables) as role tayt"]

    serverApp["Tayt Runtime Server (:server)
[Container Process: Java 25 LTS / Spring Boot 4.2]
Serves /api/v1/studioRequests (Create, dual-pool List, :cancel, :approve, :reject) and cross-table Alias checks on POST /api/v1/studios"]

    database["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 + PostGIS 3.7]
Enforces cross-table Alias registry + private reason/actor isolation in tayt_admin and own-row SELECT RLS for tayt_user"]
  end

  requesterActor -->|"Submits, lists (mine=true), & cancels own Studio requests [HTTPS/HTTP]"| haproxy
  instanceAdminActor -->|"Lists moderation queue & approves/rejects requests via /api/v1/studioRequests* [HTTPS/HTTP]"| haproxy
  yamlConfig -.->|"Loaded at startup via spring.config.import"| serverApp
  haproxy -->|"Forwards GET / and static assets [HTTP :8080]"| frontendStatic
  haproxy -->|"Forwards /healthz and /api/* [HTTP :8080]"| serverApp
  migrationCli -->|"Executes V1..V7 DDL as role tayt [JDBC :5432]"| database
  serverApp -->|"Session & mine=true reads as tayt_user RLS; request DML, admin queue, & Studio creation as tayt_admin [JDBC :5432]"| database
```

#### Level 3 — C4 Component Diagram (`:server`, `:api`, `:database`, `:common`, and `:frontend` Request & Moderation Components)

```mermaid
flowchart TB
  browserSpa["SolidJS Web App (:frontend)
[Browser SPA]
Renders Request-a-Studio form, Your-Studio-Requests list (:cancel & sharedReason), and Instance Admin Studio-Requests review panel (:approve & dual-reason :reject)"]

  pgDb["PostgreSQL 19 Database (database)
[Container: tayt_admin.reserved_studio_aliases, tayt_admin.studio_request*, & tayt_user.studio*]"]

  subgraph serverJvm["Runtime Server Process (:server — Spring Boot 4.2 on Java 25 Virtual Threads)"]
    secChain["TaytSecurityConfiguration & SecurityFilterChain
[Component: :server.security]
Authenticates tayt_session cookie -> TaytAuthenticatedPrincipal and enforces csrf.spa() (X-XSRF-TOKEN) on POST /api/v1/studioRequests*"]

    subgraph apiModule[":api Module (org.larpconnect.tayt.api)"]
      reqCtrl["StudioRequestController & StudioRequestInputValidator
[Component: Spring MVC @RestController]
Serves POST /api/v1/studioRequests, GET /api/v1/studioRequests (mine=true|false & state), and :cancel / :approve / :reject"]

      reqSpi["StudioRequestService SPI & Record DTOs
[Component: @NullMarked Interface & DTOs]
Separates requester-safe projections from Instance Admin projections (privateRejectionReason, decidedBy, requesterEmail)"]
    end

    subgraph serverModule[":server Module (org.larpconnect.tayt.server)"]
      cfgGuard["StudioProperties, DatabaseProperties, & ConfigurationStartupGuard
[Component: @ConfigurationProperties Records]
Binds ADMIN_APPROVAL, max-open-requests-per-user (1), requests.max-concurrency (1), admin pool (6), & sum < auth.admin.max-concurrency (5)"]

      authSessSvc["DefaultAuthSessionService
[Component: Application Service]
Computes maxOpenRequestsPerUser, openRequestCount, and canRequestStudio on GET /api/auth/session via @Primary tayt_user RLS"]

      reqSvc["DefaultStudioRequestService & StudioRequestBulkhead
[Component: Application Service]
Routes mine=true reads through StudioReadBulkhead (@Primary tayt_user) and Create/Admin-List/:cancel/:approve/:reject through StudioRequestBulkhead (@AdminDatabase)"]
    end

    subgraph dbModule[":database Module (org.larpconnect.tayt.database)"]
      reqRepo["StudioRequestRepository
[Component: Dual-Pool JdbcClient Repository]
Reads requester-owned rows on @Primary tayt_user RLS; executes FOR NO KEY UPDATE submission, :cancel, :approve, :reject, & admin queue on @AdminDatabase"]

      studioRepo["StudioRepository & UserAccountRepository
[Component: Dual-Pool JdbcClient Repositories]
Claims tayt_admin.reserved_studio_aliases on direct/invite POST /api/v1/studios and counts own studio_request_open_aliases in UserAccountSnapshot"]
    end

    subgraph commonModule[":common Module (org.larpconnect.tayt.common)"]
      reqId["StudioRequestId (UUIDv7) & UuidGenerator
[Component: @Immutable Identifier]
Mints and parses RFC 9562 UUIDv7 identifiers for studioRequests/{id}"]
    end
  end

  browserSpa -->|"Calls /api/auth/session and /api/v1/studioRequests* with X-XSRF-TOKEN"| secChain
  secChain -->|"Dispatches"| reqCtrl
  reqCtrl -->|"Calls"| reqSpi
  reqSvc -.->|"Implements"| reqSpi
  cfgGuard -->|"Configures"| authSessSvc
  cfgGuard -->|"Configures"| reqSvc
  reqSvc -->|"Mints IDs via"| reqId
  authSessSvc -->|"Reads snapshot via"| studioRepo
  reqSvc -->|"Executes via"| reqRepo
  reqRepo -->|"tayt_user RLS (mine=true) & tayt_admin (mutations + admin queue)"| pgDb
  studioRepo -->|"tayt_user RLS & tayt_admin reserved_studio_aliases"| pgDb
```

#### C4 Boundary Notes & Assumptions
- **Zero Container or Proxy Routing Drift**: HAProxy (`docker/haproxy/haproxy.cfg`) already routes `/api/*` to `:server`, and Caddy (`docker/frontend/Caddyfile`) continues serving the SolidJS **App** from `/` while returning `404` on unknown static paths (`ADR-0008`).
- **Dual-Tier Database Visibility Inside `tayt_admin`**: Unlike `tayt_admin.studio_invites` (`ADR-0018`, `100%` hidden from `tayt_user`), **Studio** requests have *split* visibility requirements: requesting **Users** must read their own request count on every `GET /api/auth/session` and browse their own request history (`GET /api/v1/studioRequests?mine=true`, including `sharedRejectionReason`) without touching `@AdminDatabase`, while **never** gaining SQL visibility into other **Users**' pending **Aliases**, deciding-admin identities, or `privateRejectionReason`. `V7__add_studio_requests.sql` enforces this directly in PostgreSQL via separate 3NF–5NF tables and table-level ACL + forced RLS boundaries.
- **Magic-Link Composition**: Per `ADR-0018`, a valid single-use `inviteToken` on `POST /api/v1/studios` continues to authorize immediate **Studio** creation even when `tayt.studios.registration.mode` is `ADMIN_APPROVAL` (still subject to the cross-table `tayt_admin.reserved_studio_aliases` uniqueness check so an invite cannot hijack an **Alias** currently held by a `PENDING` request).

## Goals / Non-Goals

**Goals:**
- Unlock `ADMIN_APPROVAL` in `tayt.studios.registration.mode` (`ADMIN_ONLY` | `INVITE_ONLY` | `ADMIN_APPROVAL` | `SELF_SERVE`), completing all four planned **Studio** registration modes, alongside `tayt.studios.registration.max-open-requests-per-user: 1` (`>= 1`).
- Ship `V7__add_studio_requests.sql` in `:migration` defining twelve 3NF–5NF `NOT NULL` tables in `tayt_admin`:
  - `tayt_admin.reserved_studio_aliases` (`tayt_admin`-only supertype **Alias** registry referenced by both `tayt_user.studios.alias` and `tayt_admin.studio_request_open_aliases.alias` for race-free cross-table **Alias** reservation under `READ COMMITTED`),
  - Eight own-row `FOR SELECT TO tayt_user` forced-RLS tables (`studio_requests`, `studio_request_descriptions`, `studio_request_notes`, `studio_request_open_aliases`, `studio_request_approvals`, `studio_request_rejections`, `studio_request_shared_rejection_reasons`, `studio_request_cancellations`) so `GET /api/auth/session` and `GET /api/v1/studioRequests?mine=true` execute `100%` on `@Primary` `tayt_user`, and
  - Three `tayt_admin`-only moderation attribution and private-note tables (`studio_request_approval_actors`, `studio_request_rejection_actors`, `studio_request_private_rejection_reasons`) with zero `tayt_user` privileges and `ON DELETE RESTRICT` on all actor/**Studio** audit foreign keys.
- Scale `@AdminDatabase` defaults cleanly (`tayt.database.admin.max-pool-size: 6`, `tayt.auth.admin.max-concurrency: 5`, and `tayt.studios.requests.max-concurrency: 1`) and enforce `create + invites + invites.inspect + requests < tayt.auth.admin.max-concurrency` (`1 + 1 + 1 + 1 = 4 < 5 < 6`) in `ConfigurationStartupGuard`.
- Expose spec-first Google AIP `/api/v1/studioRequests` (`POST` create, `GET` cursor-paginated `mine=true` vs. **Instance Admin** queue with optional `state` filter, requester `POST /api/v1/studioRequests/{studioRequest}:cancel`, **Instance Admin** unconditional `POST /api/v1/studioRequests/{studioRequest}:approve`, and **Instance Admin** dual-reason `POST /api/v1/studioRequests/{studioRequest}:reject`) and extend `GET /api/auth/session` (`StudioRegistrationPolicy`) with `maxOpenRequestsPerUser`, `openRequestCount`, and `canRequestStudio`.
- Deliver requester **Request a studio** + **Your studio requests** (`:cancel` and `sharedRejectionReason`) and **Instance Admin** **Studio requests** review (`:approve` and dual-reason `:reject`) workflows in `:frontend`, verified end-to-end by `:integration` Cucumber suites.

**Non-Goals:**
- In-place editing of an already-submitted `PENDING` request (a requesting **User** who wants to change their proposed `alias`, `displayName`, `description`, or `requestNote` cancels their `PENDING` request via `:cancel` and submits a fresh request).
- Multi-round comment threads or appeal workflows on a single `StudioRequest` (moderation is a clean single-step state machine: `PENDING -> APPROVED | REJECTED | CANCELLED`, after which a rejected or cancelled **User** may submit a new request within their caps).
- Outbound email or push notifications when a request is submitted, approved, or rejected (requesters view status and `sharedRejectionReason` directly in the workspace; notification channels are future platform work).
- Post-creation **Studio** settings editing, staff/role management (**Superuser**, **Organizer**, **Logistics Staff**), or **Studio** deletion/archival (deferred to dedicated **Studio** management changes).

## Decisions

### Decision 1: Race-Free Cross-Table `PENDING` Alias Reservation via `tayt_admin.reserved_studio_aliases` Supertype Registry

- **Choice**: Introduce a single-column supertype registry table `tayt_admin.reserved_studio_aliases` in `V7__add_studio_requests.sql` (`tayt_admin`-only, zero `tayt_user` privileges, forced RLS `FOR ALL TO tayt, tayt_admin`):
  - `alias TEXT PRIMARY KEY` carrying the identical `[a-z]`-leading non-UUID `3..63` kebab-case `CHECK` constraint (`reserved_studio_aliases_alias_check`, including `'studio-requests'` and `'studio-invites'` reserved words) as `tayt_user.studios.alias`.
  - Backfill existing **Studios** during `V7` via `INSERT INTO tayt_admin.reserved_studio_aliases (alias) SELECT alias FROM tayt_user.studios;` and add `ALTER TABLE tayt_user.studios ADD CONSTRAINT studios_alias_reserved_fk FOREIGN KEY (alias) REFERENCES tayt_admin.reserved_studio_aliases (alias) ON DELETE RESTRICT;`.
  - Reference `tayt_admin.reserved_studio_aliases (alias) ON DELETE RESTRICT` from `tayt_admin.studio_request_open_aliases (alias TEXT NOT NULL UNIQUE)`.
  - Maintain `reserved_studio_aliases` across all four lifecycle transitions inside single `@AdminDatabase` transactions:
    1. **Direct or Invite `POST /api/v1/studios`**: `INSERT INTO tayt_admin.reserved_studio_aliases (alias)` -> `INSERT INTO tayt_user.studios (...)`. If the **Alias** is already owned by an active **Studio** *or* held by a `PENDING` **Studio** request, PostgreSQL raises a unique-constraint violation (`23505`) on `reserved_studio_aliases_pkey`, rolling back the transaction (without burning any `inviteToken`) and mapping cleanly to HTTP `409 Conflict`.
    2. **Request Submission (`POST /api/v1/studioRequests`)**: `INSERT INTO tayt_admin.reserved_studio_aliases (alias)` -> `INSERT INTO tayt_admin.studio_requests (..., requested_alias, ...)` -> `INSERT INTO tayt_admin.studio_request_open_aliases (request_id, alias)`. Duplicate key maps to HTTP `409 Conflict`.
    3. **Request Cancellation (`:cancel`) or Rejection (`:reject`)**: `DELETE FROM tayt_admin.studio_request_open_aliases WHERE request_id = :id` -> `DELETE FROM tayt_admin.reserved_studio_aliases WHERE alias = :requestedAlias` -> `INSERT INTO studio_request_cancellations` (or `studio_request_rejections` + child tables). The **Alias** is immediately reusable by any **Studio** or new request, while `studio_requests.requested_alias` preserves the immutable historical **Alias** that was originally requested.
    4. **Request Approval (`:approve`)**: `DELETE FROM tayt_admin.studio_request_open_aliases WHERE request_id = :id` -> `INSERT INTO tayt_user.studios (..., alias, ...)` -> `INSERT INTO studio_request_approvals (...)`. Notice that `tayt_admin.reserved_studio_aliases` is **kept in place** during `:approve`—transferring ownership seamlessly from `studio_request_open_aliases` to `tayt_user.studios` with zero window in which a concurrent transaction could snipe the **Alias**!
- **Rationale**:
  - **Eliminates PostgreSQL `READ COMMITTED` phantom-read races without table locks**: Checking `NOT EXISTS (SELECT 1 FROM tayt_user.studios WHERE alias = ?)` in one statement and `INSERT INTO studio_request_open_aliases` in another—while a concurrent `POST /api/v1/studios` checks `NOT EXISTS (SELECT 1 FROM studio_request_open_aliases WHERE alias = ?)` and inserts into `tayt_user.studios`—suffers from classic write-skew / phantom-read anomalies under `READ COMMITTED` where *both* transactions commit the same **Alias**! Converging both active and `PENDING` **Aliases** onto `tayt_admin.reserved_studio_aliases (alias PRIMARY KEY)` lets PostgreSQL's unique B-tree index serialize concurrent claims across both endpoints atomically.
  - **Zero global pending-alias enumeration leak to `tayt_user`**: Because PostgreSQL evaluates `FOREIGN KEY` constraints as table owner `tayt` only during DML writes (which `tayt_user` never performs), `tayt_user` needs zero `SELECT` privilege on `tayt_admin.reserved_studio_aliases`. Thus an ordinary `tayt_user` session cannot query `reserved_studio_aliases` to enumerate unapproved **Studio** names being requested by other **Users**.
  - **Historical fidelity after release**: Storing `requested_alias` on `tayt_admin.studio_requests` (without a unique constraint) while holding the active reservation in `1:0..1` `studio_request_open_aliases` + `reserved_studio_aliases` allows multiple rejected/cancelled requests over time to have proposed the same **Alias** without losing audit history.
- **Alternatives Considered**:
  - *Cross-table `SELECT NOT EXISTS` checks under `SERIALIZABLE` isolation or `pg_advisory_xact_lock(hashtext(alias))`*: Rejected because `SERIALIZABLE` introduces retry complexity across unrelated predicates, and advisory locks do not enforce declarative relational integrity if a future query forgets the lock, whereas a `PRIMARY KEY` + `FOREIGN KEY ... ON DELETE RESTRICT` supertype table is enforced declaratively by PostgreSQL on every write.
  - *Create inactive/draft rows directly in `tayt_user.studios` while `PENDING`*: Rejected because `tayt_user.studios` is directory-readable to all authenticated **Users** (`studios_user_select` RLS in `V5`, `ADR-0017`) and carries a UUIDv4 `public_id` meant only for real **Studios**; placing unapproved requests in `tayt_user.studios` would leak pending troupes publicly or require breaking directory RLS and adding nullable/draft flags across `studios`.

### Decision 2: Dual-Visibility 3NF–5NF `tayt_admin.studio_request*` Decomposition Separating Requester-Readable Facts from Admin-Only Moderation Metadata

- **Choice**: Partition the remaining eleven 3NF–5NF `NOT NULL` tables in `V7__add_studio_requests.sql` across two explicit PostgreSQL privilege and Row-Level Security tiers inside `tayt_admin`:
  - **Tier A — Own-Row `FOR SELECT TO tayt_user` Forced-RLS Tables (8 tables; `GRANT SELECT ... TO tayt_user`, zero `tayt_user` DML grants)**:
    1. `tayt_admin.studio_requests`:
       - `id UUID PRIMARY KEY` (`CHECK (uuid_extract_version(id) IS NOT DISTINCT FROM 7)`),
       - `requested_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT`,
       - `display_name TEXT NOT NULL` (`1..120` trimmed single-line chars, matching `studios_display_name_check`),
       - `requested_alias TEXT NOT NULL` (matching `studios_alias_check`),
       - `created_at TIMESTAMPTZ NOT NULL`,
       - Indexes: `idx_studio_requests_user_created_at_id (requested_by_user_id, created_at DESC, id DESC)` and `idx_studio_requests_created_at_id (created_at DESC, id DESC)`.
       - RLS for `tayt_user`: `USING (requested_by_user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid)`.
    2. `tayt_admin.studio_request_descriptions` (`1:0..1`):
       - `request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_requests (id) ON DELETE CASCADE`,
       - `description TEXT NOT NULL` (`1..2000` normalized `\n` multi-line chars, matching `studio_descriptions_description_check`; copied into `tayt_user.studio_descriptions` upon `:approve`).
    3. `tayt_admin.studio_request_notes` (`1:0..1`):
       - `request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_requests (id) ON DELETE CASCADE`,
       - `request_note TEXT NOT NULL` (`1..1000` normalized `\n` multi-line chars, non-blank, no `\r`/`\t`/control/bidi chars).
    4. `tayt_admin.studio_request_open_aliases` (`1:0..1`, present *only* while `PENDING`):
       - `request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_requests (id) ON DELETE CASCADE`,
       - `alias TEXT NOT NULL UNIQUE REFERENCES tayt_admin.reserved_studio_aliases (alias) ON DELETE RESTRICT`.
    5. `tayt_admin.studio_request_approvals` (`1:0..1`):
       - `request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_requests (id) ON DELETE CASCADE`,
       - `studio_id UUID NOT NULL UNIQUE REFERENCES tayt_user.studios (id) ON DELETE RESTRICT`,
       - `approved_at TIMESTAMPTZ NOT NULL`.
    6. `tayt_admin.studio_request_rejections` (`1:0..1`):
       - `request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_requests (id) ON DELETE CASCADE`,
       - `rejected_at TIMESTAMPTZ NOT NULL`.
    7. `tayt_admin.studio_request_shared_rejection_reasons` (`1:0..1`):
       - `request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_request_rejections (request_id) ON DELETE CASCADE`,
       - `shared_reason TEXT NOT NULL` (`1..500` normalized `\n` multi-line chars, non-blank, no `\r`/`\t`/control/bidi chars).
    8. `tayt_admin.studio_request_cancellations` (`1:0..1`):
       - `request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_requests (id) ON DELETE CASCADE`,
       - `cancelled_at TIMESTAMPTZ NOT NULL`.
    - Child tables (2–8) enforce non-recursive `FOR SELECT TO tayt_user` forced RLS referencing parent `tayt_admin.studio_requests`:
      `USING (EXISTS (SELECT 1 FROM tayt_admin.studio_requests sr WHERE sr.id = request_id AND sr.requested_by_user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid))`.
  - **Tier B — Strictly `tayt_admin`-Isolated Moderation Attribution & Private Note Tables (3 tables + `reserved_studio_aliases`; ZERO `GRANT` to `tayt_user`, forced RLS `FOR ALL TO tayt, tayt_admin` only)**:
    9. `tayt_admin.studio_request_approval_actors` (`1:1` with approvals, isolated from `tayt_user`):
       - `request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_request_approvals (request_id) ON DELETE CASCADE`,
       - `approved_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT`.
    10. `tayt_admin.studio_request_rejection_actors` (`1:1` with rejections, isolated from `tayt_user`):
       - `request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_request_rejections (request_id) ON DELETE CASCADE`,
       - `rejected_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT`.
    11. `tayt_admin.studio_request_private_rejection_reasons` (`1:0..1`, isolated from `tayt_user`):
       - `request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_request_rejections (request_id) ON DELETE CASCADE`,
       - `private_reason TEXT NOT NULL` (`1..1000` normalized `\n` multi-line chars, non-blank, no `\r`/`\t`/control/bidi chars).
  - **Audit Foreign-Key Integrity (`ON DELETE RESTRICT`)**: Consistent with `ADR-0018`, every actor and **Studio** foreign key (`studio_requests.requested_by_user_id`, `studio_request_approvals.studio_id`, `studio_request_approval_actors.approved_by_user_id`, and `studio_request_rejection_actors.rejected_by_user_id`) uses `ON DELETE RESTRICT`; only intra-aggregate `request_id` child foreign keys use `ON DELETE CASCADE`.
- **Rationale**:
  - **Zero `@AdminDatabase` traffic on `GET /api/auth/session` and `GET /api/v1/studioRequests?mine=true`**: Every browser load and workspace refresh calls `GET /api/auth/session` (computing `openRequestCount` and `canRequestStudio`), and requesters view their requests via `GET /api/v1/studioRequests?mine=true`. Executing both queries `100%` on `@Primary` `tayt_user` (10-connection pool) via own-row RLS keeps routine userland traffic completely off `@AdminDatabase` (`ADR-0006`, `ADR-0014`, `ADR-0017`).
  - **Defense-in-depth PostgreSQL column/table privacy**: Splitting `studio_request_approval_actors`, `studio_request_rejection_actors`, and `studio_request_private_rejection_reasons` into separate `tayt_admin`-only tables with zero `tayt_user` grants guarantees that even a bug in a `tayt_user` SQL projection *cannot* leak `privateReason` or which **Instance Admin** approved or rejected a request—PostgreSQL itself denies table access (`42501 permission denied`).
  - **Strict 3NF–5NF zero-nullable-column invariant**: Optional `description`, `requestNote`, `open_alias`, terminal outcome (`approval` vs. `rejection` vs. `cancellation`), `sharedReason`, and `privateReason` each live in `1:0..1` `NOT NULL` tables with mutual exclusion serialized by `SELECT ... FOR NO KEY UPDATE` on `tayt_admin.studio_requests`.
- **Alternatives Considered**:
  - *Keep all `studio_request*` tables `100%` private to `tayt_admin` (zero `tayt_user` grants)*: Rejected because `GET /api/auth/session` needs `openRequestCount` to compute `canRequestStudio` on every authenticated page load, which would force every session check onto the small `@AdminDatabase` HikariCP pool.
  - *Put `approved_by_user_id` on `studio_request_approvals` and `rejected_by_user_id` / `private_reason` on `studio_request_rejections` while granting table-level `SELECT` (or column-level `GRANT SELECT (request_id, rejected_at)`) to `tayt_user`*: Rejected because column-level ACLs are brittle under `SELECT *` / schema evolution and nullable reason columns violate 3NF–5NF (`ADR-0009`, `ADR-0014`); dedicated `1:1` actor tables and `1:0..1` reason tables enforce isolation cleanly at the table boundary.

### Decision 3: Google AIP `/api/v1/studioRequests` Contract, Submission Quotas vs. Unconditional `:approve`, Sum-Bounded `@AdminDatabase` Bulkheads, and Deadlock-Free Lock Ordering

- **Choice**:
  - **Configuration & Sum-Bounded `@AdminDatabase` Bulkhead Scaling (`ADR-0006`, `ADR-0016`, `ADR-0018`)**:
    - `tayt.studios.registration.mode`: unlocks `ADMIN_APPROVAL` alongside `ADMIN_ONLY`, `INVITE_ONLY`, and `SELF_SERVE` (default remains `ADMIN_ONLY`).
    - `tayt.studios.registration.max-open-requests-per-user`: `int` defaulting to `1`, validated `>= 1` at startup.
    - `tayt.studios.requests.max-concurrency`: `int` defaulting to `1`, validated `>= 1` at startup, backing `StudioRequestBulkhead` for all `@AdminDatabase` `/api/v1/studioRequests*` operations (`POST` create, **Instance Admin** `GET` list, `:cancel`, `:approve`, `:reject`).
    - Bump default `tayt.database.admin.max-pool-size` from `5` to `6` (in `DatabaseProperties.AdminPool` `@DefaultValue("6")` and `application.yaml`) and default `tayt.auth.admin.max-concurrency` from `4` to `5` (in `AuthProperties` / `DefaultAdminAuthBulkhead` fallback, `ConfigurationStartupGuard.DEFAULT_ADMIN_BULKHEAD_CONCURRENCY`, and `application.yaml`).
    - `ConfigurationStartupGuard` enforces:
      1. `tayt.auth.admin.max-concurrency < tayt.database.admin.max-pool-size` (`5 < 6`), and
      2. `create + invites + invites.inspect + requests < tayt.auth.admin.max-concurrency` (`1 + 1 + 1 + 1 = 4 < 5`).
      This preserves dedicated 1-slot sub-bulkheads for Studio creation, invite management, invite `:inspect`, and Studio request workflows while still guaranteeing reserved `@AdminDatabase` concurrency and pool headroom for `/api/auth/*` OIDC login, session lookup, and logout!
  - **Session Capability Policy (`GET /api/auth/session` -> `StudioRegistrationPolicy`)**:
    - Extend `StudioRegistrationPolicy` with `maxOpenRequestsPerUser` (`int >= 1`), `openRequestCount` (`int >= 0`, counted from `tayt_admin.studio_request_open_aliases` via `@Primary` `tayt_user` own-row RLS inside `UserAccountRepository`), and `canRequestStudio` (`boolean`).
    - In `ADMIN_APPROVAL` mode:
      - **Instance Admins** have `canCreateStudio: true` and `canRequestStudio: false` (admins create **Studios** directly via `POST /api/v1/studios`, including optional `ownerEmail` delegation, rather than submitting requests to themselves).
      - Onboarded non-**Instance Admins** have `canCreateStudio: false` and `canRequestStudio: true` iff `openRequestCount < maxOpenRequestsPerUser` **and** `ownedStudioCount + openRequestCount < maxOwnedStudiosPerUser`.
      - Non-onboarded **Users** have `canCreateStudio: false` and `canRequestStudio: false`.
    - In `ADMIN_ONLY`, `INVITE_ONLY`, and `SELF_SERVE` modes, `canRequestStudio` is always `false` (while `openRequestCount` is still reported accurately so a **User** with a previously submitted request can see and `:cancel` it if an operator later switches modes).
  - **Google AIP `/api/v1/studioRequests` Endpoints (`ADR-0004`, `ADR-0013`)**:
    1. `POST /api/v1/studioRequests` (`StudioRequestBulkhead`, `@AdminDatabase`, `X-XSRF-TOKEN` required):
       - Payload `CreateStudioRequestPayload`: `displayName` (`1..120` trimmed single-line chars), `alias` (`StudioAlias`), optional `description` (`1..2000` normalized `\n` multi-line chars; blank treated as omitted), and optional `requestNote` (`1..1000` normalized `\n` multi-line chars; blank treated as omitted).
       - Requires `mode == ADMIN_APPROVAL` (`403` otherwise) and `onboardingCompleted == true` (`403` otherwise). Rejects **Instance Admins** with `403` (`Instance admins can create Studios directly without submitting an approval request.`) so `canRequestStudio == false` and backend enforcement match `1:1`.
       - Locks `SELECT id FROM tayt_user.users WHERE id = :actorUserId FOR NO KEY UPDATE`, counts `openRequestCount` (`studio_request_open_aliases` joined to `studio_requests`) and `ownedStudioCount` (`tayt_user.studio_admins`), and fails with HTTP `409` `ProblemDetail` if `openRequestCount >= maxOpenRequestsPerUser` or `ownedStudioCount + openRequestCount >= maxOwnedStudiosPerUser`.
       - Inserts `tayt_admin.reserved_studio_aliases` (`409` on duplicate **Alias** across active **Studios** or `PENDING` requests), `studio_requests` (UUIDv7 `StudioRequestId`), `studio_request_open_aliases`, optional `studio_request_descriptions`, and optional `studio_request_notes`.
       - Returns `201 Created` (`Location: /api/v1/studioRequests/<uuidv7>`) with the requester-view `StudioRequest`.
    2. `GET /api/v1/studioRequests`:
       - Query parameters: optional `mine` (`boolean`, default `false`), optional `state` (`PENDING` | `APPROVED` | `REJECTED` | `CANCELLED`), optional `pageSize` (`1..100`, default `20`), and optional opaque Base64URL `pageToken` encoding `(created_at, request_id)` ordered `created_at DESC, id DESC` (plus filter fingerprint `{mine, state}` so a `pageToken` minted for one filter cannot be replayed against another filter!).
       - When `mine=true`: permitted for any authenticated **User** (in **any** registration mode so historical or pre-mode-switch requests remain accessible), executed `100%` on `@Primary` `tayt_user` RLS under `StudioReadBulkhead`, returning requester-scoped `StudioRequest` items (`name`, `state`, `displayName`, `alias`, optional `description`, optional `requestNote`, `createTime`, optional `approveTime`, optional `rejectTime`, optional `cancelTime`, optional `sharedRejectionReason`, optional `approvedStudio`: `"studios/<public_id>"`, optional `approvedStudioAlias`) and **never** populating `privateRejectionReason`, `requester`, `requesterDisplayName`, `requesterEmail`, `decidedBy`, or `decidedByEmail`.
       - When `mine=false` (or omitted): requires authenticated **Instance Admin** (`403` otherwise), executed on `@AdminDatabase` under `StudioRequestBulkhead`, returning admin-scoped `StudioRequest` items enriched with `requester` (`"users/<public_id>"`), `requesterDisplayName`, `requesterEmail` (primary email), optional `privateRejectionReason`, and optional moderator attribution (`decidedBy`: `"users/<public_id>"`, `decidedByEmail`).
    3. `POST /api/v1/studioRequests/{studioRequest}:cancel` (`StudioRequestBulkhead`, `@AdminDatabase`, `X-XSRF-TOKEN` required):
       - Allowed in **any** registration mode (so a **User** can always cancel their own `PENDING` request even if an operator changes `registration.mode`).
       - Validates `{studioRequest}` as UUIDv7 (`400` if malformed), locks `SELECT id, requested_by_user_id, requested_alias FROM tayt_admin.studio_requests WHERE id = :id FOR NO KEY UPDATE` (`404` if absent, `403` if `requested_by_user_id != actorUserId`), verifies `studio_request_open_aliases` exists (`409` if already `APPROVED`, `REJECTED`, or `CANCELLED`), deletes `studio_request_open_aliases` and `reserved_studio_aliases`, inserts `studio_request_cancellations`, and returns `200 OK` with the requester-scoped `StudioRequest` (`state: "CANCELLED"`).
    4. `POST /api/v1/studioRequests/{studioRequest}:approve` (`StudioRequestBulkhead`, `@AdminDatabase`, `X-XSRF-TOKEN` required):
       - Requires authenticated **Instance Admin** (`403` otherwise; allowed across any registration mode so pending requests queued before a mode switch can still be adjudicated).
       - Locks `tayt_admin.studio_requests` `FOR NO KEY UPDATE` (`404` if absent), verifies `PENDING` via `studio_request_open_aliases` (`409` if already terminal), and **unconditionally** approves regardless of the requester's current `ownedStudioCount`.
       - Deletes `studio_request_open_aliases` (keeping `tayt_admin.reserved_studio_aliases` intact!), mints a new `StudioId` (UUIDv7) + `PublicStudioId` (UUIDv4), inserts `tayt_user.studios`, copies optional `studio_request_descriptions` into `tayt_user.studio_descriptions`, inserts `tayt_user.studio_admins (studio_id, requested_by_user_id, now)`, inserts `studio_request_approvals` + `studio_request_approval_actors (request_id, actorUserId)`, and returns `200 OK` with the admin-scoped `StudioRequest` (`state: "APPROVED"`, `approvedStudio`, `approvedStudioAlias`).
    5. `POST /api/v1/studioRequests/{studioRequest}:reject` (`StudioRequestBulkhead`, `@AdminDatabase`, `X-XSRF-TOKEN` required):
       - Requires authenticated **Instance Admin** (`403` otherwise).
       - Optional JSON body `RejectStudioRequestPayload` (empty body or `{}` valid): optional `sharedReason` (`1..500` normalized `\n` multi-line chars; blank treated as omitted) and optional `privateReason` (`1..1000` normalized `\n` multi-line chars; blank treated as omitted).
       - Locks `tayt_admin.studio_requests` `FOR NO KEY UPDATE` (`404` if absent), verifies `PENDING` (`409` if already terminal), deletes `studio_request_open_aliases` and `reserved_studio_aliases` (releasing the **Alias** immediately), inserts `studio_request_rejections` + `studio_request_rejection_actors (request_id, actorUserId)` + optional `studio_request_shared_rejection_reasons` + optional `studio_request_private_rejection_reasons`, and returns `200 OK` with the admin-scoped `StudioRequest` (`state: "REJECTED"`).
  - **Deadlock-Free Global Row-Lock Ordering**:
    - `POST /api/v1/studioRequests`: locks `tayt_user.users` (`FOR NO KEY UPDATE`) -> inserts new `reserved_studio_aliases` + new `studio_requests` (no existing `studio_requests` row locked).
    - `:cancel`, `:approve`, `:reject`: verify **Instance Admin** status (for `:approve`/`:reject`), then lock `tayt_admin.studio_requests` (`FOR NO KEY UPDATE`) without needing a `FOR NO KEY UPDATE` lock on `tayt_user.users` (because `:cancel` and `:reject` only *release* quota, and `:approve` is unconditional!).
    - `POST /api/v1/studios`: locks `tayt_user.users` -> optional `tayt_admin.studio_invites` -> inserts `reserved_studio_aliases` + `studios`.
    - Because no transaction ever locks `studio_requests` and then `users`, **AB-BA deadlocks across request submission, cancellation, moderation, and direct/invite Studio creation are impossible**.
- **Rationale**:
  - Enforcing both `openRequestCount < maxOpenRequestsPerUser` and `ownedStudioCount + openRequestCount < maxOwnedStudiosPerUser` at submission time blocks request-queue flooding and prevents a **User** already at their ownership cap from tying up **Aliases** via `PENDING` requests, while unconditional `:approve` prevents surprise moderation failures if the requester concurrently redeemed a magic-link invite while waiting.
  - Separating `mine=true` (`@Primary` `tayt_user` RLS) from `mine=false` (`@AdminDatabase` admin queue) on `GET /api/v1/studioRequests` follows Google **AIP-132** collection listing while preserving strict dual-pool and field-visibility boundaries.
- **Alternatives Considered**:
  - *Separate `/api/v1/admin/studioRequests` collection for Instance Admins*: Rejected because Google **AIP-132** favors a single canonical resource collection (`studioRequests/{id}`) with role-appropriate query filtering (`mine=true`) and field projection rather than duplicating resource paths under `/admin/`.
  - *Keep `tayt.database.admin.max-pool-size` at `5` and share a single bulkhead across invites and requests*: Rejected because Slice 2 demonstrated that separate 1-slot sub-bulkheads (`create`, `invites`, `invites.inspect`, and now `requests`) prevent user-initiated traffic (`POST /api/v1/studioRequests` or `:inspect`) from starving **Instance Admin** moderation, and bumping default `@AdminDatabase` pool size from `5` to `6` (`auth.admin.max-concurrency: 5`) preserves exact 1-for-1 isolation at negligible memory cost (`+1` idle JDBC connection).

### Decision 4: SolidJS Workspace Requester & Instance Admin Moderation UX Within `< 500` SLOC Component Limits

- **Choice**:
  - **Requester Experience (`frontend/src/studios/`)**:
    - When `studioRegistration.mode === "ADMIN_APPROVAL"` and no `USABLE` `#invite=<token>` is active:
      - Render clear policy copy explaining that **Users** can request a **Studio** for **Instance Admin** review (or, when `canRequestStudio === false` due to reaching `maxOpenRequestsPerUser` or `maxOwnedStudiosPerUser`, explain whether an open request is already awaiting review or the ownership limit has been reached).
      - When `studioRegistration.canRequestStudio === true`, render an accessible **"Request a studio"** form (`StudioRequestSection.tsx`) with live `[a-z]` non-UUID **Alias** derivation/validation, optional **Public description** (`<= 2000` chars), and optional **Note to admins** (`<= 1000` chars, labeled clearly as visible only to **Instance Admins** and the requester).
      - If a `USABLE` `#invite=<token>` magic link *is* active in `ADMIN_APPROVAL` mode, continue surfacing the Slice 2 active-invite banner and instant **"Create studio"** redemption form (`ADR-0018`).
    - Render **"Your studio requests"** whenever `studioRegistration.mode === "ADMIN_APPROVAL"` or `studioRegistration.openRequestCount > 0` (fetching `GET /api/v1/studioRequests?mine=true`), showing each request's state badge (`PENDING`, `APPROVED`, `REJECTED`, `CANCELLED`), proposed `displayName` and `alias`, **"Cancel request"** action on `PENDING` items (refreshing session + requests + studios upon completion), `approvedStudioAlias` on `APPROVED` items, and `sharedRejectionReason` (when present) on `REJECTED` items—never rendering `privateRejectionReason` or moderator identity.
  - **Instance Admin Moderation Panel (`StudioAdminRequestsPanel.tsx`)**:
    - Rendered for **Instance Admins** (`user.instanceAdmin === true`) alongside the existing direct **Create studio** and **Studio invites** panels.
    - Defaults to showing `PENDING` requests (`GET /api/v1/studioRequests?state=PENDING`) with a filter switch for **Pending** vs. **All requests** and **"Load more"** cursor pagination.
    - Displays requester `requesterDisplayName` + `requesterEmail`, `displayName`, `alias`, optional `description`, and optional `requestNote`.
    - Provides one-click **"Approve"** (`POST /api/v1/studioRequests/{id}:approve`, refreshing both the moderation queue and the workspace **Studios** directory) and an expandable **"Reject"** form with two clearly distinguished optional textareas:
      - **"Reason shared with requester (optional)"** (`maxLength={500}`)
      - **"Private admin note (optional — visible only to instance admins)"** (`maxLength={1000}`)
    - On historical `APPROVED` / `REJECTED` items in **All requests**, displays `decidedByEmail`, `sharedRejectionReason`, and `privateRejectionReason` (clearly badged as **Private admin note**).
  - Keep each new SolidJS module focused (`frontend/src/api/studioRequestClient.ts`, `frontend/src/studios/StudioRequestSection.tsx`, `frontend/src/studios/StudioAdminRequestsPanel.tsx`, and modular state helpers) so every file stays comfortably below `500` SLOC.
- **Rationale**:
  - Visually separating **"Reason shared with requester"** from **"Private admin note (visible only to instance admins)"** at the moment of rejection eliminates accidental disclosure of internal moderation notes while making constructive feedback effortless.
  - Showing **"Your studio requests"** whenever `mode === "ADMIN_APPROVAL"` *or* `openRequestCount > 0` guarantees a **User** is never stranded with an invisible `PENDING` request if an operator transitions `registration.mode` later.
- **Alternatives Considered**:
  - *Separate `/studio-requests` client route*: Rejected because Caddy serves `/` without SPA fallback (`ADR-0008`), and workspace cards keep onboarding, **Studios**, requests, and **Instance Admin** tools unified on one cohesive dashboard until multi-view Studio routing is introduced.

## Risks / Trade-offs

- **[Risk] Two concurrent callers (`POST /api/v1/studios` and `POST /api/v1/studioRequests`) race for the same `alias` under PostgreSQL `READ COMMITTED`** -> **Mitigation**: Both transactions insert into `tayt_admin.reserved_studio_aliases (alias PRIMARY KEY)` before inserting into `tayt_user.studios` or `tayt_admin.studio_request_open_aliases`, so PostgreSQL's unique index serializes cross-table claims atomically and maps the loser to HTTP `409 Conflict` without phantom reads or table locks.
- **[Risk] Private rejection note (`privateReason`) or deciding **Instance Admin** identity leaks to the requesting **User** via SQL or DTO reuse** -> **Mitigation**: Enforce defense-in-depth at **both** layers: (1) PostgreSQL stores `studio_request_approval_actors`, `studio_request_rejection_actors`, and `studio_request_private_rejection_reasons` in `tayt_admin`-only tables with **zero** `GRANT`s to `tayt_user`, and `GET /api/v1/studioRequests?mine=true` executes on `@Primary` `tayt_user`; (2) `:cancel` returns a requester-scoped projection stripped of admin fields, and `:integration` Cucumber tests assert both SQL `42501 permission denied` for `tayt_user` and absence of `privateRejectionReason` / `decidedBy*` on requester HTTP responses and DOM views.
- **[Risk] Adding a fourth `@AdminDatabase` Studio sub-bulkhead could starve `/api/auth/*` if pool defaults remained at `5`** -> **Mitigation**: Bump default `tayt.database.admin.max-pool-size` to `6` and `tayt.auth.admin.max-concurrency` to `5`, add `tayt.studios.requests.max-concurrency: 1`, and enforce `create + invites + invites.inspect + requests < tayt.auth.admin.max-concurrency` (`4 < 5 < 6`) in `ConfigurationStartupGuard`.
- **[Risk] Deleting a **User** or **Studio** in future account-lifecycle features could silently cascade-delete moderation history or resurrect a terminal request** -> **Mitigation**: Use `ON DELETE RESTRICT` on `studio_requests.requested_by_user_id`, `studio_request_approvals.studio_id`, `studio_request_approval_actors.approved_by_user_id`, and `studio_request_rejection_actors.rejected_by_user_id` (`ON DELETE CASCADE` applies solely to intra-request `request_id` child tables), verified directly by `:integration` PostgreSQL constraint tests.
- **[Risk] `pageToken` minted for `mine=true` or `state=PENDING` is replayed against `mine=false` or `state=REJECTED`** -> **Mitigation**: Bind `{mine, state}` into the cursor payload alongside `(created_at, id)` and reject mismatched cursor replays with HTTP `400` `ProblemDetail` (and always evaluate authorization for `mine=false` before cursor decoding so non-admins receive `403`).

## Migration Plan

1. **Pre-Launch Flyway Migration (`V7__add_studio_requests.sql`)**: Runs automatically via `:migration` in `docker/server/entrypoint.sh` as DDL owner `tayt` before `:server` starts. Creates `tayt_admin.reserved_studio_aliases`, backfills any existing `tayt_user.studios.alias` values (`INSERT INTO tayt_admin.reserved_studio_aliases (alias) SELECT alias FROM tayt_user.studios`), attaches `studios_alias_reserved_fk` (`ON DELETE RESTRICT`), and creates the eleven `tayt_admin.studio_request*` tables, indexes, `SELECT` grants on the eight requester-readable tables, and forced RLS policies.
2. **Configuration Upgrade**: Default `tayt.studios.registration.mode` remains fail-closed `ADMIN_ONLY`. Default `tayt.database.admin.max-pool-size` increases from `5` to `6` and `tayt.auth.admin.max-concurrency` increases from `4` to `5` automatically for deployments inheriting defaults; operators who explicitly pinned `tayt.database.admin.max-pool-size` or `tayt.auth.admin.max-concurrency` in custom `/etc/tayt/tayt.yaml` receive an immediate, self-explanatory `ConfigurationStartupGuard` message at boot if `create + invites + invites.inspect + requests >= tayt.auth.admin.max-concurrency`.
3. **Rollback**: Prior to `ADMIN_APPROVAL` adoption, `V7` is backward-compatible except for `studios_alias_reserved_fk` requiring `reserved_studio_aliases` inserts on `POST /api/v1/studios`; if rolling back `:server` to a pre-Slice-3 binary after `V7` ran, drop `CONSTRAINT studios_alias_reserved_fk` on `tayt_user.studios` before starting the older `:server` image.

## Open Questions

- None. All existing in-force ADRs (`ADR-0001` through `ADR-0009` and `ADR-0011` through `ADR-0018`) remain valid without supersession; one new additive ADR (`ADR-0019`) will record the cross-table `reserved_studio_aliases` registry, dual-visibility 3NF–5NF `tayt_admin.studio_request*` moderation schema, and `/api/v1/studioRequests` workflow architecture.

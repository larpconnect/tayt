## Context

**Tayt** (**Skein**) currently authenticates **Individuals** via Google OIDC (`GET /api/auth/login/google` and `GET /api/auth/callback/google`), atomically provisioning a **User** across `tayt_user.{users, user_profiles, user_emails, user_email_verifications, user_primary_emails}` and `tayt_admin.{oauth_identities, user_sessions}` and immediately rendering `SignedInWorkspaceCard` in `:frontend` based on `GET /api/auth/session`. Today, `tayt_user.user_profiles` stores only `display_name` (seeded once from Google's `name` claim), no onboarding completion state exists, no `/api/v1` resource endpoints exist, and `:test`'s `OpenApiContractValidator` matches only literal path strings (`declaredStatusCodes.get(route)`).

Prior in-force repository ADRs reviewed before authoring this design (all twelve `accepted`, none superseded):
- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`): Enforces Spotless, Checkstyle (`500` file SLOC, `50` method SLOC, `10` cyclomatic complexity, `200` NPath complexity), ErrorProne + NullAway (**Null-Marked**), SpotBugs + FindSecBugs, and JaCoCo (`85%` line / `90%` branch).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`): Centralizes external library versions in `gradle/libs.versions.toml` (**Version Catalog**) constrained via `:parent` and `:bom` **Java Platforms** (including `Caffeine`, already available on `:server`).
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`): Confines library modules (`:api`, `:database`) to one explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** each, keeping `:api` and `:database` mutually independent beneath `:server` (**Module Composition Root**).
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`): Governs `api/src/main/resources/openapi/openapi.json` (`3.1.0`), closed JSON schemas (`additionalProperties: false`), RFC 9457 `ProblemDetail` errors, `OpenApiRouteParityTest`, and `:test` JSON Schema `2020-12` wire validation.
- `adr/0005-standalone-spring-free-flyway-migration-cli.md` (`accepted`): Executes Flyway SQL scripts in `migration/src/main/resources/db/migration/` as role `tayt` prior to scrubbing migration credentials and launching `:server`.
- `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` (`accepted`): Establishes `tayt` (DDL schema owner), `tayt_admin` (`@AdminDatabase` pool with default DML across `tayt_admin` and `tayt_user`), and `tayt_user` (`@Primary` pool with default DML on `tayt_user` and `USAGE`-only visibility on `tayt_admin` designed for explicit per-table `GRANT SELECT ON tayt_admin.<table> TO tayt_user` opt-in).
- `adr/0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md` (`accepted`) and `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md` (`accepted`): Govern `:frontend` OpenAPI TypeScript drift checks (`openapi-schema.d.ts`), Vitest `85%` / `90%` coverage gates, Caddy **Static Web Tier** (`default-src 'self'` CSP), and HAProxy **Front Door Proxy** split routing (`acl is_api_subpath path_beg /api/` -> `server:8080`).
- `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md` (`accepted`): Establishes `NOT NULL` 3NF–5NF identity/OAuth tables across `tayt_user` (`ENABLE` + `FORCE ROW LEVEL SECURITY` scoped to transaction-local `tayt.current_user_id`, with `tayt_user.user_profiles` already writable by `tayt_user` for own rows) and `tayt_admin`.
- `adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md` (`accepted`): Establishes `/api/auth/*` BFF OIDC controllers, hashed `tayt_session` database cookies, and `Origin` / `Sec-Fetch-Site` mutation CSRF checks.
- `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md` (`accepted`): Requires RFC 9562 UUIDv7 internal primary keys (`EntityId`, `UserId`) and UUIDv4 external `PublicUserId` identifiers for **Users** and **Studios**, forbidding sequential entity IDs.
- `adr/0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md` (`accepted`): Standardizes `:server` ECS JSON structured logging and `X-Trace-Id` **Correlation ID** response headers referencing `#/components/schemas/TraceId`.

### C4 Architecture Views (Strict C4 Notation)

#### Level 2 — C4 Container Diagram (`Tayt` Post-Auth Onboarding Gate and Google AIP `/api/v1` Profile Slice)

```mermaid
flowchart TB
  userActor["Authenticated User
[Person]
Signs in with Google, completes initial Profile onboarding, and edits Display name, Pronouns, and Background in a web browser"]

  googleOidc["Google OIDC Provider
[External System: accounts.google.com]
Authenticates Google accounts and issues verified RS256 ID Tokens"]

  cucumberRunner["Cucumber + Testcontainers Runner (:integration)
[External Test System: JUnit 6 / Cucumber / Testcontainers]
Drives Chromium onboarding & Profile edits, validates templated /api/v1/* OpenAPI responses, and audits PostgreSQL ACLs/RLS"]

  chromiumBrowser["Headless Chromium Browser
[External Test Container: selenium/standalone-chromium]
Exercises sign-in -> onboarding gate -> pronoun chip click -> workspace inline Profile edit -> sign-out"]

  subgraph taytSystem["Tayt [Software System]"]
    haproxy["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Published on :8080; forwards /healthz, /api/auth/*, and /api/v1/* to server via existing /api/ prefix ACL; forwards / & static assets to frontend"]

    frontendStatic["Static Web Tier (frontend)
[Container: Caddy 2.11 Alpine, non-root & read-only]
Serves SolidJS App rendering SignedOutWelcomeCard, OnboardingCard (pronoun quick-pick chips + bio), and SignedInWorkspaceCard (inline Edit profile)"]

    serverContainer["Tayt Application Container (server)
[Container: Java 25 LTS Runtime Image]
Runs pre-launch :migration (V1..V3 DDL + seeded pronoun_presets), then Spring Boot 4.2 :server exposing /healthz, /api/auth/*, and AIP-aligned /api/v1/*"]

    database["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 + PostGIS 3.7]
Hosts tayt_admin (oauth_*, user_sessions, RLS-read user_onboarding_completions, read-only pronoun_presets) and RLS-protected tayt_user (users, user_profiles, user_profile_pronouns, user_profile_backgrounds, user_emails*)"]
  end

  userActor -->|"Loads /, inspects /api/auth/session, lists /api/v1/pronounPresets, posts :completeOnboarding, & patches /api/v1/users/me/profile [HTTP(S), JSON & Cookies]"| haproxy
  userActor <-->|"OIDC 302 redirect & callback [HTTPS]"| googleOidc
  haproxy -->|"Forwards / and static bundle [HTTP :8080]"| frontendStatic
  haproxy -->|"Forwards /healthz, /api/auth/*, and /api/v1/* [HTTP :8080]"| serverContainer
  serverContainer -->|"V1..V3 DDL (tayt), atomic onboarding TXs (tayt_admin), & RLS Profile reads/PATCHes + preset reads (tayt_user) [JDBC :5432]"| database
  cucumberRunner -->|"Automates browser & SQL audits [WebDriver / psql]"| chromiumBrowser
  chromiumBrowser -->|"Navigates http://haproxy:8080/ [HTTP]"| haproxy
```

#### Level 3 — C4 Component Diagram (`:api`, `:server`, `:database`, and `:test` Onboarding & Profile Seam)

```mermaid
flowchart TB
  haproxyEdge["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]"]

  pgDb["PostgreSQL 19 Database
[Container: Schemas tayt_admin & tayt_user]"]

  subgraph serverJvm["Runtime Server Process (:server — Spring Boot 4.2 on Java 25 Virtual Threads)"]
    subgraph apiModule[":api Module (org.larpconnect.tayt.api)"]
      authController["AuthController
[Component: Spring MVC @RestController]
Exposes /api/auth/*; GET /api/auth/session now includes boolean onboardingCompleted on AuthenticatedUserResponse"]

      profileController["ProfileController, PronounPresetController & ApiMutationGuardFilter
[Component: Spring MVC @RestControllers + Pre-Body Servlet Filter]
Exposes GET & PATCH /api/v1/users/{user}/profile, POST /api/v1/users/{user}:completeOnboarding, GET /api/v1/pronounPresets, and GET /api/v1/pronounPresets/{pronounPreset}; enforces pre-body same-origin 403, JSON Content-Type 415, and 32 KB body cap 413"]

      profilePort["ProfileService, PronounPresetService & AIP DTOs
[Component: Port Interfaces + Java 25 Records + UpdateMask Parser]
Validates users/me vs UUIDv4 public_id, AIP-161 updateMask, single-line vs multi-line text rules, and pagination parameters"]
    end

    subgraph serverModule[":server Module (org.larpconnect.tayt.server)"]
      profileOrchestrator["DefaultProfileService & DefaultPronounPresetService
[Component: IOSP-Lite Orchestrators + @ConcurrencyLimit + Bounded Caffeine Cache]
Resolves active tayt_session -> internal UserId + PublicUserId, enforces @ConcurrencyLimit (503), caches ordered pronoun_presets in Caffeine, routes initial :completeOnboarding to @AdminDatabase, and routes post-onboarding replays + Get/UpdateProfile to @Primary RLS"]
    end

    subgraph dbModule[":database Module (org.larpconnect.tayt.database)"]
      adminOnboardingRepo["AdminAuthRepository (Onboarding Extension)
[Component: @AdminDatabase JdbcClient Adapter]
Atomically updates tayt_user.{user_profiles, user_profile_pronouns, user_profile_backgrounds} and inserts tayt_admin.user_onboarding_completions (ON CONFLICT DO NOTHING)"]

      userProfileRepo["UserAccountRepository & PronounPresetRepository
[Component: @Primary JdbcClient Adapters]
Executes RLS-scoped Profile reads (joining tayt_admin.user_onboarding_completions), post-onboarding replay updates, and masked 1:0..1 upserts/deletes on tayt_user.*, plus read-only SELECTs on tayt_admin.pronoun_presets"]
    end
  end

  haproxyEdge -->|"HTTP /api/auth/*"| authController
  haproxyEdge -->|"HTTP /api/v1/*"| profileController
  profileController -->|"Delegates via port"| profilePort
  profileOrchestrator -.->|"Implements"| profilePort
  profileOrchestrator -->|"Initial atomic onboarding completion TX"| adminOnboardingRepo
  profileOrchestrator -->|"RLS Profile Get/PATCH, replay updates & cached preset reads"| userProfileRepo
  adminOnboardingRepo -->|"adminDataSource (tayt_admin)"| pgDb
  userProfileRepo -->|"userDataSource (tayt_user + set_config current_user_id)"| pgDb
```

#### Dynamic View — First-Time Post-Auth Onboarding Gate and Subsequent Workspace `PATCH` Edit

```mermaid
sequenceDiagram
  actor User as Newly Signed-In User
  participant App as SolidJS App (/)
  participant API as HAProxy -> :server
  participant AdminDB as PostgreSQL (@AdminDatabase tayt_admin)
  participant UserDB as PostgreSQL (@Primary tayt_user + RLS)

  User->>App: Redirected to / after GET /api/auth/callback/google
  App->>API: GET /api/auth/session (Cookie: tayt_session)
  API->>AdminDB: Resolve active token_hash -> internal UUIDv7 user_id
  API->>UserDB: SELECT users + user_profiles + primary email + LEFT JOIN tayt_admin.user_onboarding_completions
  API-->>App: 200 {"authenticated": true, "user": {"id": "<uuidv4>", "displayName": "Alice Vane", "primaryEmail": "alice@example.org", "onboardingCompleted": false}}

  App->>API: GET /api/v1/pronounPresets?pageSize=100 (Cookie: tayt_session)
  API->>UserDB: Cache miss -> SELECT id, label, sort_order FROM tayt_admin.pronoun_presets ORDER BY sort_order LIMIT 1000
  API-->>App: 200 {"pronounPresets": [{"name": "pronounPresets/...", "displayName": "he/him"}, ...], "nextPageToken": ""}
  App-->>User: Render OnboardingCard (pre-filled "Alice Vane", 8 pronoun quick-pick chips, background textarea)

  User->>App: Click "she/they" chip, enter multi-line background, submit onboarding
  App->>API: POST /api/v1/users/me:completeOnboarding {"profile": {"displayName": "Alice Vane", "pronouns": "she/they", "background": "Parlor & Nordic larp.\nHappy to NPC."}}
  API->>UserDB: Attempt RLS updateProfileForCompletedOnboarding -> empty (not yet onboarded)
  API->>AdminDB: Single TX: UPDATE tayt_user.user_profiles + UPSERT user_profile_pronouns & user_profile_backgrounds + INSERT tayt_admin.user_onboarding_completions ON CONFLICT DO NOTHING
  API-->>App: 200 {"profile": {"name": "users/<uuidv4>/profile", "displayName": "Alice Vane", "pronouns": "she/they", "background": "...", "updateTime": "..."}, "completeTime": "..."}
  App-->>User: Transition to SignedInWorkspaceCard displaying Profile details

  User->>App: Click "Edit profile", clear background, change pronouns to "they/them", save
  App->>API: PATCH /api/v1/users/me/profile?updateMask=displayName,pronouns,background {"displayName": "Alice Vane", "pronouns": "they/them"}
  API->>UserDB: Single RLS TX (set_config current_user_id): UPDATE user_profiles + UPSERT user_profile_pronouns + DELETE FROM user_profile_backgrounds
  API-->>App: 200 {"name": "users/<uuidv4>/profile", "displayName": "Alice Vane", "pronouns": "they/them", "updateTime": "..."}
```

#### Architecture Diagram Summary
- **Boundaries & Routing**: All new resource endpoints live under `/api/v1/*`, so HAProxy's existing `path_beg /api/` rule forwards them to `:server` without modifying `docker/haproxy/haproxy.cfg` or `docker/frontend/Caddyfile` CSP (`connect-src 'self'`).
- **Responsibilities**: `:api` owns OpenAPI `3.1` contracts, pre-body `ApiMutationGuardFilter` (`403`/`415`/`413`), AIP path/mask parsing, and DTO/JSON validation; `:server` owns session-to-user resolution, `@ConcurrencyLimit` (`503`) bulkheads, bounded `Caffeine` caching of `pronounPresets`, and `@Primary`-first replay routing; `:database` owns schema-qualified SQL across `@AdminDatabase` and `@Primary` RLS runners.
- **Privilege Split**: `tayt_admin` owns lifecycle (`user_onboarding_completions`) and global preset curation (`pronoun_presets`) while granting read-only `SELECT` to `tayt_user` (with forced RLS on `user_onboarding_completions`), keeping routine reads, post-onboarding `:completeOnboarding` replays, and `PATCH` writes completely off `@AdminDatabase`.
- **Assumptions**: Pre-release `0.1.0` allows adding required `onboardingCompleted` to `AuthenticatedUserResponse` and leaving `user_onboarding_completions` empty on `V3` migration so existing dev accounts complete onboarding once on next visit.
- **Open Questions**: None unresolved; the two new durable conventions (Google AIP `/api/v1` HTTP/JSON rules and opt-in read-only `tayt_admin` tables + `1:0..1` **Profile** projections) are captured as `ADR-0013` and `ADR-0014`.

## Goals / Non-Goals

**Goals:**
- Gate first-time signed-in workspace entry behind an accessible post-authentication onboarding view (`onboardingCompleted: false`) pre-filled with the **User**'s Google display name, eight database-seeded pronoun quick-pick chips (`he/him`, `she/her`, `they/them`, `she/they`, `he/they`, `xe/xem/xyr`, `ask`, `any`) feeding a free-text pronouns input, an optional multi-line free-text background bio, and a working "Sign out" escape hatch.
- Establish Google AIP-aligned resource-oriented HTTP/JSON conventions under `/api/v1` (`AIP-121`, `AIP-122`, `AIP-131`, `AIP-132`, `AIP-134`, `AIP-136`, `AIP-140`, `AIP-142`, `AIP-156`, `AIP-158`, `AIP-161`) verified 1:1 by `OpenApiRouteParityTest`, templated path resolution in `:test`'s `OpenApiContractValidator`, and `:frontend` `openapi-typescript` drift guards.
- Maintain strict `NOT NULL` 3NF–5NF relational integrity across `tayt_admin` and `tayt_user` with zero nullable columns and zero sequential entity IDs.
- Enable inline **"Edit profile"** re-editing of `displayName`, `pronouns`, and `background` from `SignedInWorkspaceCard` via `PATCH /api/v1/users/me/profile` over the `@Primary` `tayt_user` RLS pool.

**Non-Goals:**
- Additional **Profile** sections beyond display name, pronouns, and background bio (such as dietary restrictions, accessibility needs, or emergency contacts, which will arrive in later vertical slices).
- Admin UI or `/api/v1` mutation endpoints (`Create`/`Update`/`Delete`) for curating `tayt_admin.pronoun_presets` at runtime (presets are declaratively seeded by Flyway `V3` in this slice).
- Cross-**User** public **Profile** viewing (all `/api/v1/users/{user}/*` calls in this slice authorize exclusively the authenticated **User**'s own account).
- Pre-account staged OIDC registration before `tayt_user.users` creation (account creation remains immediate on OIDC callback).

## Decisions

### 1. Adopt Google AIP Resource-Oriented `/api/v1` Endpoints Paired with `/api/auth/session` Onboarding Flag

**Choice**: Keep OAuth/session BFF endpoints at `/api/auth/*` (adding `onboardingCompleted: boolean` to `AuthenticatedUserResponse` on `GET /api/auth/session`) and expose domain resources under `/api/v1`:
- `GET /api/v1/users/{user}/profile` (`GetProfile` — AIP-131, AIP-156 singleton returning `Profile` directly: `{ name, displayName, pronouns?, background?, updateTime }`).
- `PATCH /api/v1/users/{user}/profile?updateMask=...` (`UpdateProfile` — AIP-134, AIP-156, AIP-161; comma-separated `camelCase` field paths `displayName`, `pronouns`, `background`, or `*`; omitted `updateMask` implies populated non-empty mutable fields in the request body; empty `updateMask=` is a no-op returning the current `Profile`; listing `pronouns` or `background` in `updateMask` with an omitted/empty/whitespace value deletes its `1:0..1` row; triggers zero lifecycle side effects).
- `POST /api/v1/users/{user}:completeOnboarding` (`CompleteOnboarding` — AIP-136 custom method accepting `{ profile, updateMask? }` and returning `CompleteOnboardingResponse` `{ profile, completeTime }`; attempts `@Primary` `tayt_user` RLS `updateProfileForCompletedOnboarding` first so post-onboarding replays apply **Profile** updates and preserve original `completeTime` without touching `@AdminDatabase`, falling back to a single atomic `@AdminDatabase` transaction only on initial completion).
- `GET /api/v1/pronounPresets?pageSize=...&pageToken=...` (`ListPronounPresets` — AIP-132, AIP-158; default `pageSize = 50`, max `100` coerced per AIP-132, negative `pageSize` or invalid `pageToken` rejected with `400`, returning `{ pronounPresets: [{ name: "pronounPresets/<uuidv7>", displayName }], nextPageToken }` consumed by `:frontend` via `pageSize=100` `nextPageToken` pagination) and `GET /api/v1/pronounPresets/{pronounPreset}` (`GetPronounPreset` — AIP-131).
- Support `users/me` as an AIP-122 resource ID alias alongside the **User**'s UUIDv4 `public_id`, always emitting canonical `"users/<public_id>/profile"` in responses, and declare closed RFC 9457 `application/problem+json` error schemas across `400` (including root trailing JSON tokens), `401` (triggering `:frontend` sign-out transition), `403`, `404`, `413` (`> 32 KB` body), `415` (non-`application/json` `Content-Type`), `500`, and `503` (`@ConcurrencyLimit` saturation with `Retry-After: 1`).

**Rationale**: AIP-134 explicitly discourages `PUT` (because adding future **Profile** fields like dietary or accessibility preferences would break older `PUT` callers) and forbids embedding lifecycle state transitions inside `Update` methods, while AIP-136 prescribes `POST ...:camelCaseVerb` for state transitions. Separating `PATCH .../profile` (`@Primary` `tayt_user` RLS) from `POST ...:completeOnboarding` (initial `@AdminDatabase` atomic write, with post-onboarding replays short-circuiting on `@Primary` `tayt_user` RLS) mirrors the database privilege boundary 1:1 while keeping steady-state traffic off `tayt_admin`. Keeping a lightweight `onboardingCompleted` boolean on `GET /api/auth/session` avoids an extra blocking round-trip before `App.tsx` decides whether to mount `OnboardingCard` or `SignedInWorkspaceCard`.

**Alternatives considered**:
- *Single `PUT /api/profile` endpoint switching pools internally*: Violates AIP-134 (`PUT` breaks forward compatibility when **Profile** gains new fields, and `Update` must not mutate lifecycle state) and hides the `@AdminDatabase` transition behind a standard update route.
- *Embed full `pronouns`, `background`, and `pronounPresets` inside `GET /api/auth/session`*: Bloats every session check (including future lightweight auth probes) with full multi-kilobyte bio text and static preset catalogs.

### 2. Extend `:test` `OpenApiContractValidator` with Deterministic Templated Path Matching

**Choice**: Enhance `OpenApiContractValidator` in `:test` so `validateResponse` resolves concrete paths (such as `/api/v1/users/me:completeOnboarding` or `/api/v1/users/550e8400-e29b-41d4-a716-446655440000/profile`) by checking exact literal `OpenApiRoute` keys first, then matching segment-by-segment against compiled OpenAPI `3.1` path templates supporting `{param}` whole-segment variables and AIP-136 `{param}:literalVerb` custom-method segments.

**Rationale**: Prior routes (`/healthz`, `/api/auth/*`) had zero path parameters, so literal `Map.get` sufficed. Supporting `{param}` and `{param}:verb` directly in `:test` preserves `ADR-0004`'s wire-validation guarantee across both WebMvc slice tests and `:integration` Cucumber scenarios without weakening route specificity.

**Alternatives considered**:
- *Pass template strings manually to `assertValidResponse` in tests*: Error-prone and fails to test that the actual concrete request URI matches a documented OpenAPI path pattern.

### 3. Partition Lifecycle & Preset Tables in `tayt_admin` (Opt-In `SELECT` to `tayt_user`) and Optional Profile Facts as `1:0..1` Projections in `tayt_user`

**Choice**: In `V3__add_profile_details_and_onboarding.sql`:
1. `tayt_admin.user_onboarding_completions (user_id UUID PRIMARY KEY REFERENCES tayt_user.users(id) ON DELETE CASCADE, completed_at TIMESTAMPTZ NOT NULL)` with `GRANT SELECT ON tayt_admin.user_onboarding_completions TO tayt_user`, `ENABLE` + `FORCE ROW LEVEL SECURITY`, `FOR ALL TO tayt, tayt_admin USING (true) WITH CHECK (true)`, and `FOR SELECT TO tayt_user USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid)`.
2. `tayt_admin.pronoun_presets (id UUID PRIMARY KEY, label TEXT NOT NULL UNIQUE, sort_order INTEGER NOT NULL UNIQUE, created_at TIMESTAMPTZ NOT NULL)` with `uuid_extract_version(id) = 7`, `label = btrim(label) AND length(label) > 0`, `sort_order > 0`, deterministic UUIDv7 seed rows for `he/him` (`1`), `she/her` (`2`), `they/them` (`3`), `she/they` (`4`), `he/they` (`5`), `xe/xem/xyr` (`6`), `ask` (`7`), and `any` (`8`), and `GRANT SELECT ON tayt_admin.pronoun_presets TO tayt_user` (no RLS needed because all rows are public-to-authenticated platform reference data and `tayt_user` holds zero write grants).
3. `tayt_user.user_profile_pronouns (user_id UUID PRIMARY KEY REFERENCES tayt_user.users(id) ON DELETE CASCADE, pronouns TEXT NOT NULL, updated_at TIMESTAMPTZ NOT NULL)` and `tayt_user.user_profile_backgrounds (user_id UUID PRIMARY KEY REFERENCES tayt_user.users(id) ON DELETE CASCADE, background TEXT NOT NULL, updated_at TIMESTAMPTZ NOT NULL)` with `length(btrim(...)) > 0` `CHECK` constraints and `ENABLE` + `FORCE ROW LEVEL SECURITY` (`FOR ALL TO tayt, tayt_admin`; `FOR ALL TO tayt_user` scoped to `tayt.current_user_id`).

**Rationale**: Realizes `ADR-0006`'s explicit per-table cross-schema `SELECT` opt-in while upholding `ADR-0009`'s strict `NOT NULL` 3NF–5NF discipline and `ADR-0011`'s ban on sequential entity IDs (`sort_order` is display ordering, while `pronoun_presets.id` is UUIDv7). `tayt_user` cannot forge or delete `user_onboarding_completions`, cannot pollute global `pronoun_presets` with unmoderated custom text, and cannot enumerate other **Users**' onboarding status because forced RLS on `tayt_admin.user_onboarding_completions` fails closed to zero rows unless `tayt.current_user_id` matches `user_id`.

**Alternatives considered**:
- *Nullable `pronouns`, `background`, and `onboarded_at` columns on `tayt_user.user_profiles`*: Violates `ADR-0009`'s `NOT NULL` 3NF–5NF invariant and lets `tayt_user` arbitrarily rewrite or clear `onboarded_at`.
- *Shared writable `tayt_user.pronouns` dictionary driving quick-pick chips*: Allows any authenticated **User**'s custom input to pollute quick-pick suggestions visible to other **Users**.

### 4. Pre-Body Mutation Guarding, Unicode-Hardened Text Normalization, Concurrency Bulkheads, and Bounded `Caffeine` Preset Caching

**Choice**:
- Register `ApiMutationGuardFilter` in `:api` (ordered immediately after `ApiSecurityHeadersFilter` and `ApiTraceIdFilter`) backed by `SameOriginRequestValidator` across `POST /api/auth/logout`, `POST /api/v1/users/{user}:completeOnboarding`, and `PATCH /api/v1/users/{user}/profile`:
  - **Pre-body Same-Origin `403`**: When `Sec-Fetch-Site` is present, permit **only** `same-origin` (case-insensitive)—rejecting `cross-site`, `same-site`, `none`, or any other value, duplicate `Origin` or `Sec-Fetch-Site` header lines, and mismatched `Origin` headers with HTTP `403` `application/problem+json` (`Cache-Control: no-store` and `X-Trace-Id`) before opening the request stream.
  - **Pre-body Media-Type `415` & `32 KB` Body Cap `413`**: On `/api/v1/*` `POST` and `PATCH` requests, reject missing, malformed, duplicate, or non-`application/json` `Content-Type` headers pre-body with HTTP `415` `application/problem+json`, reject `Content-Length > 32,768` immediately with HTTP `413` `application/problem+json`, wrap request streams in `BoundedServletInputStream` to abort chunked payloads exceeding `32 KB` (`32,768` bytes) with `413`, and reject root trailing JSON tokens in custom deserializers with `400`.
- Add `MultilineText` alongside `ControlCharacters` in `:common` (`org.larpconnect.tayt.common.text`) normalizing `\r\n` and `\r` to `\n` while rejecting all other ASCII C0 (`< 0x20` except `\n`), DEL (`0x7F`), and C1 (`0x80..0x9F`) controls, Unicode bidirectional override/embedding/isolate/mark controls (`U+061C`, `U+200E..U+200F`, `U+202A..U+202E`, `U+2066..U+2069`), and Unicode line/paragraph separators (`U+2028`, `U+2029`) for `background` (`1..2000` chars after `.strip()`, or cleared when blank), while `ControlCharacters.containsControlChar` enforces the same control, bidi, and separator ban (including `\n`) on single-line `displayName` (`1..200` chars) and `pronouns` (`1..100` chars).
- Protect `:server`'s 5-connection `tayt_admin` HikariCP pool via Spring `@ConcurrencyLimit` (`ThrottlePolicy.REJECT`, default `3` concurrent calls per service group, returning HTTP `503` `application/problem+json` with `Retry-After: 1`) on `DefaultProfileService` and `DefaultPronounPresetService`, and short-circuit post-onboarding `:completeOnboarding` replays through `@Primary` `tayt_user` RLS (`UserAccountRepository.updateProfileForCompletedOnboarding`) so `@AdminDatabase` `completeOnboarding` runs only on a **User**'s initial onboarding completion.
- Cache the immutable list of `PronounPreset` rows in `:server` using a bounded `Caffeine` cache (`maximumSize = 1` list entry, `expireAfterWrite = 15m`, injected monotonic `Ticker`) populated via `@Primary` `tayt_user` (bounded by a defensive `LIMIT 1000` query), while `:frontend` follows `nextPageToken` pagination (`pageSize=100` with a max-page cap and seen-token cycle guard) and transitions immediately to the signed-out state on any HTTP `401` from `/api/v1/*`.

**Rationale**: Cookie-authenticated `POST` and `PATCH` JSON endpoints require strict pre-body `Sec-Fetch-Site: same-origin` / `Origin` checks, `Content-Type: application/json` enforcement, and a `32 KB` payload ceiling so cross-site form posts or oversized streams fail closed before parsing (`OWASP API4` / `API8`). Rejecting Unicode bidirectional overrides/isolates and `U+2028`/`U+2029` separators alongside C0/DEL/C1 controls prevents Trojan Source / visual-spoofing and log/line-splitting hazards while preserving clean `\n` paragraphs. Combining `@ConcurrencyLimit` (`503`) with `@Primary` RLS replay routing prevents `/api/v1/*` bursts or repeated `:completeOnboarding` calls from starving the 5-connection `tayt_admin` pool, and bounded `Caffeine` caching eliminates repetitive preset queries.

**Alternatives considered**:
- *Permitting `Sec-Fetch-Site: none` or validating media-type/CSRF only inside controllers after body buffering*: Weakens browser Fetch Metadata defense against bookmarklet/extension-triggered mutations and wastes memory/CPU parsing untrusted or oversized payloads.
- *Unbounded `ConcurrentHashMap` or startup-only memory list for presets*: Violates bounded caching discipline (`Caffeine`) and prevents database-side preset updates from refreshing without a JVM restart.

### 5. Three-State `:frontend` Shell with Shared Accessible Profile Form Controls

**Choice**: Update `frontend/src/App.tsx` and `frontend/src/api/profileClient.ts` so authenticated sessions branch cleanly on `session.user.onboardingCompleted`, paginate presets safely, and handle session expiry deterministically:
- `false` -> Render `OnboardingCard` (`data-testid="onboarding-view"`) fetching `GET /api/v1/pronounPresets?pageSize=100` (looping across `nextPageToken` pages until `""` with a defensive page cap and seen-token cycle check), pre-filling `displayName` from `session.user.displayName`, rendering clickable quick-pick chips that set the `pronouns` text input (highlighting the active chip when input matches and still allowing free typing), rendering a multi-line `<textarea>` for `background`, submitting `POST /api/v1/users/me:completeOnboarding`, and exposing the "Sign out" button.
- `true` -> Render `SignedInWorkspaceCard` (`data-testid="signed-in-view"`), fetching `GET /api/v1/users/me/profile` to display `displayName`, `pronouns` (when present), and multi-line `background` (when present, rendered safely as plain text paragraphs/pre-line without `innerHTML`), keeping **"Edit profile"** disabled until the profile load succeeds (with a **"Retry"** recovery button on load error so unhydrated forms never overwrite persisted optional rows) and saving inline edits via `PATCH /api/v1/users/me/profile?updateMask=displayName,pronouns,background`.
- On any HTTP `401` response from `/api/v1/*`, abort remaining authenticated requests, clear in-memory **User** and **Profile** state, and transition `App.tsx` back to the signed-out welcome view displaying the problem detail notice.

**Rationale**: Reusing one accessible form fields component across onboarding and workspace editing keeps client bundle size small, guarantees identical validation and quick-pick chip UX in both places, prevents silent data-loss or stale-DOM retention on transient errors or expired sessions, and preserves strict `default-src 'self'` CSP compliance without client-side URL routing changes (since Caddy returns `404` on unmapped static paths per `ADR-0008`).

**Alternatives considered**:
- *Separate `/onboarding` browser URL path*: Conflicts with `ADR-0008`, where Caddy intentionally returns HTTP `404` on unmapped paths rather than SPA fallback rewrites to `index.html`.

## Risks / Trade-offs

- `[Existing Cucumber auth scenarios expect immediate workspace view on first OIDC login]` -> Update `auth.feature` and step definitions in `:integration` so first-time OIDC sign-in asserts the post-auth onboarding gate (`data-testid="onboarding-view"`), exercises completing onboarding into `data-testid="signed-in-view"` (plus sign-out directly from onboarding or after onboarding), and verifies returning onboarded **Users** bypass onboarding directly into `SignedInWorkspaceCard`.
- `[Forgetting FORCE ROW LEVEL SECURITY on tayt_admin.user_onboarding_completions when granting SELECT to tayt_user would leak user_id existence across tenants]` -> Enable both `ENABLE ROW LEVEL SECURITY` and `FORCE ROW LEVEL SECURITY` on `tayt_admin.user_onboarding_completions` in `V3` and assert zero-row fail-closed + cross-user isolation as `tayt_user` in `:integration`'s `ComposeAuthDatabaseInspector`.
- `[Spring MVC PathPatternParser treats colons inside {var:regex} differently from colons outside {var}:verb]` -> Declare `@PostMapping("/api/v1/users/{user}:completeOnboarding")` with `:completeOnboarding` strictly outside the closing brace `}` and verify 1:1 `getPatternValues()` parity in `OpenApiRouteParityTest` plus MockMvc dispatch in `:api` slice tests.
- `[Pre-V3 User rows in local dev databases lack a user_onboarding_completions row]` -> Intentional and safe: existing dev **Users** are simply prompted once on next load with their existing `display_name` pre-filled, completing onboarding in one click.

## Migration Plan

1. **Pre-Launch Flyway `V3` Execution**: On container startup (`docker/server/entrypoint.sh`), `:migration` runs `V3__add_profile_details_and_onboarding.sql` as role `tayt` after `V1` and `V2`, creating the four `NOT NULL` tables, seeding the eight UUIDv7 `pronoun_presets` rows, applying `ENABLE` / `FORCE ROW LEVEL SECURITY` policies, and granting `SELECT` on `tayt_admin.user_onboarding_completions` and `tayt_admin.pronoun_presets` to `tayt_user` before scrubbing `TAYT_DATABASE_MIGRATION_*` and `exec`-ing `:server`.
2. **Existing Data Handling**: No backfill into `tayt_admin.user_onboarding_completions` is performed during `V3`; pre-existing `tayt_user.users` rows retain their `tayt_user.user_profiles.display_name` and seamlessly enter the one-time onboarding confirmation gate on next session load.
3. **Rollback Strategy**: Prior to public production launch, rolling back the release pairs redeploying the previous container image with dropping the four `V3` tables (`DROP TABLE tayt_admin.user_onboarding_completions, tayt_admin.pronoun_presets, tayt_user.user_profile_pronouns, tayt_user.user_profile_backgrounds`) and removing the `V3` entry from `tayt.flyway_schema_history`.

## Open Questions

- None blocking implementation. All twelve in-force ADRs (`ADR-0001` through `ADR-0012`) remain valid without supersession; two new durable architectural decisions introduced by this design (`ADR-0013` for Google AIP `/api/v1` HTTP/JSON resource conventions and `ADR-0014` for opt-in read-only `tayt_admin` tables paired with `1:0..1` `tayt_user` **Profile** fact projections) are drafted in the `adr` phase for confirmation.

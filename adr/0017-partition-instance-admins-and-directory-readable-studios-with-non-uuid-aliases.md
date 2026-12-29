---
status: "accepted"
date: 2026-12-29
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/business.md, glossary/technical.md), ADR-0006, ADR-0009, ADR-0011, ADR-0013, ADR-0014, ADR-0015, ADR-0016, and add-studio-onboarding-foundation change
informed: All Tayt contributors and agents
---

# ADR-0017: Partition Platform `instance_admins` and Directory-Readable `tayt_user.studios` with Non-UUID `[a-z]` Kebab-Case Aliases

## Context and Problem Statement

**Tayt** (**Skein**) is a multi-tenant platform for larpers, interactive theatre troupes, and murder mystery collectives where each **Studio** acts as an organizational tenant owned by one or more **Studio Admins**, distinct from platform-wide **Instance Admins** who administer the entire **Tayt** installation. Prior decisions established three-tier PostgreSQL role/schema isolation (`tayt`, `tayt_admin`, `tayt_user` in `ADR-0006`), 3NF–5NF `NOT NULL` identity tables (`ADR-0009`), internal RFC 9562 UUIDv7 keys paired with external UUIDv4 `public_id` columns for **Users** and **Studios** (`ADR-0011`), Google AIP `/api/v1` resource conventions (`ADR-0013`), opt-in read-only `tayt_admin` exposure to `tayt_user` alongside `1:0..1` optional projections (`ADR-0014`), and layered YAML runtime configuration (`ADR-0016`).

Introducing multi-mode **Studio** onboarding (`ADMIN_ONLY`, `SELF_SERVE`, and follow-up `INVITE_ONLY` and `ADMIN_APPROVAL` slices) raises four durable cross-cutting architectural questions:
1. How should platform-wide **Instance Admin** grants be persisted, bootstrapped from YAML configuration (`tayt.admin.bootstrap-emails`), and inspected during routine `/api/auth/session` requests without exhausting the 5-connection `@AdminDatabase` (`tayt_admin`) HikariCP pool or allowing **Users** to enumerate platform operators?
2. Which PostgreSQL schema and Row-Level Security policies should govern active **Studios**, optional **Studio** descriptions, and **Studio Admin** ownership rows so authenticated **Users** can read **Studio** cards on the `@Primary` `tayt_user` pool without bypassing onboarding mode/quota invariants or triggering PostgreSQL self-referential RLS recursion on `studio_admins`?
3. How should human-shareable **Studio** **Aliases** be constrained so `GET /api/v1/studios/{studio}` (and future `/api/v1/studios/{studio}/*` child endpoints) can resolve `{studio}` unambiguously in `O(1)` time by either UUIDv4 `public_id` or **Alias** without UUID shadowing or visual ambiguity?
4. How should per-**User** self-serve **Studio** ownership limits (`max-owned-studios-per-user`) be enforced without TOCTOU races under concurrent HTTP requests while exempting **Instance Admins** (and future single-use invite redemptions)?

## Decision Drivers

- Preserve `ADR-0006` and `ADR-0014` least-privilege pool and schema boundaries: keep routine session and `/api/v1/studios` `GET` reads on the 10-connection `@Primary` `tayt_user` RLS pool while routing policy-gated **Studio** creation and bootstrap privilege reconciliation through `@AdminDatabase` (`tayt_admin`).
- Maintain strict 3NF–5NF `NOT NULL` relational normalization (`ADR-0009`, `ADR-0014`) and UUIDv7 internal / UUIDv4 `public_id` separation (`ADR-0011`) with zero sequential integers and zero nullable columns.
- Guarantee syntactic disjointness between UUID identifiers and human-shareable **Studio** **Aliases** so humans and parsers immediately distinguish a UUID from an **Alias** (explicitly forbidding leading digits and lowercase hex UUID shapes that would otherwise match generic `[a-z0-9-]` kebab-case).
- Prevent PostgreSQL `infinite recursion detected in policy for relation` errors under `FORCE ROW LEVEL SECURITY` on membership/ownership tables while keeping non-owners from enumerating a **Studio**'s **Studio Admins**.
- Enforce per-**User** **Studio** creation quotas race-free under PostgreSQL's default `READ COMMITTED` isolation without table-wide locks or rigid SQL triggers that block exempt **Instance Admin** or invite-backed workflows.

## Considered Options

- **Option 1**: Persist **Instance Admin** grants in `tayt_admin.instance_admins` (additively reconciled from `tayt.admin.bootstrap-emails` at startup and atomically inside verified OIDC sign-in TX 2, with own-row `FOR SELECT TO tayt_user` forced RLS); place `studios`, `1:0..1` `studio_descriptions`, and `studio_admins` in `tayt_user` with direct `tayt_user` writes revoked, authenticated directory-read `FOR SELECT` RLS (`::uuid IS NOT NULL`) on `studios`/`studio_descriptions`, and non-recursive own-row `FOR SELECT` RLS on `studio_admins`; enforce `[a-z]`-leading non-UUID kebab-case **Aliases** across SQL, OpenAPI `3.1`, Java (`StudioAlias`), and TypeScript; gate `POST /api/v1/studios` behind `tayt.studios.create.max-concurrency: 2` alongside shared read bulkhead `tayt.studios.max-concurrency: 3`; and serialize self-serve ownership quotas via `@AdminDatabase` `SELECT id FROM tayt_user.users WHERE id = ? FOR NO KEY UPDATE`.
- **Option 2**: Evaluate `tayt.admin.bootstrap-emails` purely in memory against session email strings without a database table, allow generic `[a-z0-9-]` **Aliases** with "try UUID parse first, fall back to alias" query routing, and grant `INSERT` on `tayt_user.studios` directly to `tayt_user`.
- **Option 3**: Store active `studios` and `studio_admins` inside `tayt_admin` and serve all `GET /api/v1/studios*` traffic through `@AdminDatabase` without `tayt_user` Row-Level Security.

## Decision Outcome

Chosen option: "**Option 1**", because it keeps **Instance Admin** authority relational and private under own-row `tayt_user` RLS, keeps core multi-tenant `studios` in `tayt_user` for future foreign keys (**Events**, **Venues**, **Registrations**) while preventing SQL-level bypass of mode and quota checks, eliminates RLS self-recursion on `studio_admins`, makes UUIDs and **Aliases** mathematically disjoint across every layer, and enforces per-**User** ownership quotas race-free on `@AdminDatabase`.

- **Platform `tayt_admin.instance_admins` & Additive YAML Bootstrap (`ADR-0014`, `ADR-0016`)**:
  - `tayt_admin.instance_admins (user_id UUID PRIMARY KEY REFERENCES tayt_user.users (id) ON DELETE CASCADE, granted_at TIMESTAMPTZ NOT NULL)` records platform-wide **Instance Admin** privileges with zero `INSERT`/`UPDATE`/`DELETE` grants to `tayt_user`.
  - `:server` binds `tayt.admin.bootstrap-emails` (default `[]`, normalized lowercase emails) via explicit `@EnableConfigurationProperties` and reconciles matching verified **Users** additively via `ON CONFLICT (user_id) DO NOTHING` both at startup (joining `tayt_user.user_emails` and `tayt_user.user_email_verifications`, tolerating temporary database unavailability with a structured warning) and atomically inside OIDC login TX 2 under one `@AdminDatabase` bulkhead permit joining `tayt_user.user_emails` and `tayt_user.user_email_verifications`.
  - **Operational & revocation note**: `tayt.admin.bootstrap-emails` is additive-only (`ON CONFLICT (user_id) DO NOTHING`), so removing an email from YAML does not revoke an existing grant. Revoking an **Instance Admin** grant requires removing the address from `tayt.admin.bootstrap-emails` and explicitly deleting the row from `tayt_admin.instance_admins`. **Google Workspace recycled-email caveat**: because Google Workspace domains can reassign a departed employee's email address to a new Google `sub`, operators must remove departed addresses from `tayt.admin.bootstrap-emails` and delete their `tayt_admin.instance_admins` row promptly so a recycled mailbox cannot inherit **Instance Admin** privileges on sign-in.
  - `tayt_admin.instance_admins` grants `SELECT` to `tayt_user` under `ENABLE` + `FORCE ROW LEVEL SECURITY` scoped strictly to `user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid`, allowing `GET /api/auth/session` to project `user.instanceAdmin` on `@Primary` `tayt_user` without leaking other operators' identities.
- **3NF–5NF `tayt_user` Studio Schema & Non-Recursive Row-Level Security (`ADR-0006`, `ADR-0009`, `ADR-0011`, `ADR-0014`)**:
  - `tayt_user.studios` stores only mandatory `NOT NULL` facts: internal UUIDv7 `id` PK (`uuid_extract_version(id) = 7`), external UUIDv4 `public_id` `UNIQUE` (`uuid_extract_version(public_id) = 4`), trimmed single-line `display_name` (`1..120` chars, no control characters), unique `alias` (`3..63` chars), `created_at`, and `updated_at`.
  - `tayt_user.studio_descriptions` decomposes optional multi-line descriptions (`<= 2000` `\n`-normalized chars) into a `1:0..1` `NOT NULL` table keyed by `studio_id REFERENCES tayt_user.studios (id) ON DELETE CASCADE`.
  - `tayt_user.studio_admins (studio_id, user_id, granted_at, PRIMARY KEY (studio_id, user_id))` records **Studio Admin** ownership grants.
  - Direct `INSERT`, `UPDATE`, and `DELETE` privileges on `tayt_user.{studios, studio_descriptions, studio_admins}` are revoked from `tayt_user` so onboarding modes, **User** onboarding completion, and ownership quotas are enforced exclusively through `@AdminDatabase` transactions.
  - Forced `FOR SELECT TO tayt_user` RLS on `studios` and `studio_descriptions` allows reads whenever `nullif(current_setting('tayt.current_user_id', true), '')::uuid IS NOT NULL` (authenticated directory visibility, failing closed to zero rows when unset and failing closed with a cast error on malformed non-UUID session values for parity with `instance_admins` and `studio_admins`), while `studio_admins` enforces non-recursive own-row `user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid` visibility (supporting `ownedStudioCount`, `mine=true`, and `viewerIsStudioAdmin` without exposing other owners or triggering self-referential RLS recursion).
- **Disjoint Non-UUID `[a-z]` Kebab-Case Studio Aliases (`ADR-0011`, `ADR-0013`)**:
  - Every **Studio** `alias` MUST be `3..63` characters, start with an ASCII lowercase letter `[a-z]` (no leading digit), match `^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$`, exclude reserved application route tokens (`admin`, `api`, `auth`, `healthz`, `login`, `logout`, `me`, `new`, `pronoun-presets`, `pronounpresets`, `session`, `studio-invites`, `studio-requests`, `studios`, `users`, `well-known`), and MUST NOT match `8-4-4-4-12` (`^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$`) or `32`-character (`^[0-9a-f]{32}$`) lowercase hex UUID shapes.
  - This invariant is enforced identically in PostgreSQL `CHECK` constraints, OpenAPI `3.1` JSON Schema (`not`), `:common`'s `@Immutable` `StudioAlias` value `record`, and `:frontend` client validation. `GET /api/v1/studios/{studio}` classifies `{studio}` deterministically as either `PublicStudioId` (UUIDv4) or `StudioAlias` and always returns canonical `"name": "studios/<public_id>"` alongside `"alias"`.
- **Fail-Closed Registration Modes, Dedicated Bulkheads & Race-Free Per-User Quotas**:
  - `tayt.studios.registration.mode` defaults fail-closed to `ADMIN_ONLY` (supporting `ADMIN_ONLY` and `SELF_SERVE` in Slice 1, and expanding enum variants only as `INVITE_ONLY` and `ADMIN_APPROVAL` slices land).
  - Self-serve `POST /api/v1/studios` requires `onboardingCompleted = true` and serializes quota evaluation (`tayt.studios.registration.max-owned-studios-per-user`, default `3`) inside `@AdminDatabase` by locking `SELECT id FROM tayt_user.users WHERE id = ? FOR NO KEY UPDATE` before counting `tayt_user.studio_admins`. Using `FOR NO KEY UPDATE` preserves strict per-**User** self-serve quota serialization while remaining compatible with PostgreSQL `FOR KEY SHARE` foreign-key checks and preventing AB-BA deadlocks during concurrent **Instance Admin** `ownerEmail` delegations. **Instance Admins** are exempt from mode and quota restrictions and may delegate initial ownership to an existing verified **User** via `ownerEmail`.
  - Concurrency is partitioned across two bounded bulkheads: a dedicated Studio creation bulkhead `tayt.studios.create.max-concurrency` (default `2`, strictly `< tayt.auth.admin.max-concurrency`, reserving `@AdminDatabase` headroom for session lookups, logins, and logouts) and a shared Studio read bulkhead `tayt.studios.max-concurrency` (default `3`, shared across `GET /api/v1/studios*` reads on `@Primary` `tayt_user`).

### Consequences

- Good, because `GET /api/auth/session`, `GET /api/v1/studios`, and `GET /api/v1/studios/{studio}` execute `100%` on the `@Primary` `tayt_user` RLS pool without touching the 5-connection `@AdminDatabase` pool.
- Good, because UUIDv4 `public_id` values and `[a-z]` non-UUID **Aliases** form strictly disjoint sets, eliminating dual-lookup ambiguity, leading-`[a-f]` UUID collisions, and visual confusion in URLs and logs.
- Good, because future `INVITE_ONLY` (`tayt_admin.studio_invites`) and `ADMIN_APPROVAL` (`tayt_admin.studio_requests`) slices reuse `tayt_admin.instance_admins`, `StudioAlias`, and `@AdminDatabase` **Studio** materialization without schema churn on `tayt_user.studios`.
- Bad, because revoking direct `tayt_user` DML on `tayt_user.studios` routes `POST /api/v1/studios` through `@AdminDatabase` (mitigated by the dedicated `tayt.studios.create.max-concurrency: 2` bulkhead strictly `< tayt.auth.admin.max-concurrency` reserving headroom for session lookups, logins, and logouts, alongside shared `tayt.studios.max-concurrency: 3` read limiting on `@Primary` `tayt_user`).
- Bad, because future multi-admin **Studio** staff-roster screens allowing one **Studio Admin** to view co-admins of the same **Studio** on `tayt_user` will require adding a `tayt`-owned `SECURITY DEFINER` (`SET search_path = pg_catalog`) membership helper function when that slice lands.

### Confirmation

- `:migration` Flyway tests verify `V5__add_instance_admins_and_studios.sql` constraints (UUIDv7 `id`, UUIDv4 `public_id`, `[a-z]` non-UUID **Alias** `CHECK`s, reserved-token rejection, zero nullable/sequential columns) and `tayt_user` RLS / DML revocation across `tayt_admin.instance_admins` and `tayt_user.{studios, studio_descriptions, studio_admins}`.
- `:common`, `:database`, `:api`, `:server`, and `:frontend` Layer 1 unit and slice tests verify `StudioAlias` disjointness (including leading-`[a-f]` UUID rejection), OpenAPI `3.1` contract/route parity, startup + OIDC **Instance Admin** reconciliation, `ADMIN_ONLY` vs. `SELF_SERVE` enforcement, concurrent `SELECT ... FOR NO KEY UPDATE` quota serialization, and SolidJS workspace UI behavior at `>= 85%` line and `>= 90%` branch coverage.
- `:integration` Cucumber + Testcontainers suites verify end-to-end **Studio** onboarding across Compose, PostgreSQL RLS, and headless Chromium.

## Pros and Cons of the Options

### Option 1: `tayt_admin.instance_admins` + RLS-protected `tayt_user.studios` + disjoint non-UUID `[a-z]` kebab-case `StudioAlias` + `@AdminDatabase` `FOR NO KEY UPDATE` quota locking

- Good, because every security boundary (`instance_admins` privacy, `studio_admins` privacy, fail-closed `tayt.current_user_id` RLS, mode/quota enforcement, and non-UUID **Alias** disjointness) holds in both application code and PostgreSQL constraints.
- Good, because `tayt_user.studios` lives in `tayt_user`, ready for direct foreign keys from future **Event**, **Venue**, and **Registration** tables.
- Bad, because **Studio** creation crosses `@AdminDatabase` while **Studio** reads run on `@Primary` `tayt_user`.

### Option 2: In-memory YAML admin check + generic `[a-z0-9-]` aliases + direct `tayt_user` `INSERT` on `studios`

- Good, because `POST /api/v1/studios` would not use `@AdminDatabase`.
- Bad, because leading-`[a-f]` UUIDs (`a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d`) match `[a-z0-9-]` kebab-case and create UUID/**Alias** ambiguity, in-memory email checks prevent relational FK references to **Instance Admins**, and granting `INSERT` on `studios` to `tayt_user` weakens database-level defense-in-depth around registration modes and quotas.

### Option 3: Place `studios` and `studio_admins` in `tayt_admin` and serve all Studio reads via `@AdminDatabase`

- Good, because all **Studio** reads and writes would share one pool without `tayt_user` RLS policies.
- Bad, because routing routine **Studio** directory and workspace reads through the 5-connection `@AdminDatabase` pool violates `ADR-0006` and `ADR-0009` and prevents userland foreign keys from future `tayt_user` **Event** tables without cross-schema privilege sprawl.

## More Information

- Related ADRs: `adr/0006-three-tier-postgresql-role-and-schema-isolation.md`, `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md`, `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md`, `adr/0013-adopt-google-aip-resource-oriented-http-json-conventions-under-api-v1.md`, `adr/0014-expose-read-only-admin-tables-to-userland-and-decompose-optional-profile-facts.md`, `adr/0015-adopt-spring-security-filter-chain-spa-csrf-and-hashed-admin-storage-spis.md`, `adr/0016-standardize-layered-yaml-configtree-and-explicit-record-configuration-properties.md`
- Related change: `openspec/changes/add-studio-onboarding-foundation/design.md`
- Related specs: `openspec/changes/add-studio-onboarding-foundation/specs/studio-onboarding/spec.md`, `openspec/changes/add-studio-onboarding-foundation/specs/database-migrations/spec.md`
- Revisit trigger: When multi-admin **Studio** staff management requires co-admins to list other **Studio Admins** / **Superusers** of the same **Studio** (introduce a `tayt`-owned `SECURITY DEFINER` membership predicate), or when unauthenticated public **Studio** landing pages are exposed outside authenticated userland sessions.

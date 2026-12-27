---
status: "accepted"
date: 2026-12-26
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/business.md, glossary/technical.md), ADR-0005, ADR-0006, ADR-0009, ADR-0011, and add-user-onboarding-and-profile change
informed: All Tayt contributors and agents
---

# ADR-0014: Expose Read-Only `tayt_admin` Lifecycle and Reference Tables to `tayt_user` and Decompose Optional Profile Attributes as `1:0..1` `NOT NULL` Projections

## Context and Problem Statement

`ADR-0006` provisioned three `NOSUPERUSER NOBYPASSRLS` PostgreSQL roles (`tayt` DDL owner, `tayt_admin` `@AdminDatabase` administration role, and `tayt_user` `@Primary` userland role) and granted `USAGE` on `tayt_admin` to `tayt_user` specifically so future administrative or platform-reference tables could opt into cross-schema userland reads via explicit per-table `GRANT SELECT ON tayt_admin.<table> TO tayt_user`. Subsequently, `ADR-0009` placed the nine core 3NF–5NF identity and OIDC tables across `tayt_user` and `tayt_admin` with zero `tayt_user` grants on `tayt_admin.{oauth_*, user_sessions}`.

Adding post-authentication **User** onboarding, database-seeded pronoun quick-pick presets (`he/him`, `she/her`, `they/them`, `she/they`, `he/they`, `xe/xem/xyr`, `ask`, `any`), and optional portable **Profile** attributes (`pronouns` and multi-line `background` bio) introduces three coupled schema and transaction-pool questions:

1. If onboarding completion (`completed_at`) lives as a user-writable table or column in `tayt_user`, an ordinary `tayt_user` query could forge or delete completion records; conversely, if `tayt_user` cannot read its own completion state, every `GET /api/auth/session` check must make an extra `@AdminDatabase` query or join outside RLS.
2. If quick-pick pronoun presets live in a `tayt_user`-writable shared table that also accepts custom **User** pronouns, any **User**'s unmoderated free-text input would pollute global quick-pick chips shown to other **Users**.
3. Adding nullable `pronouns TEXT NULL` and `background TEXT NULL` columns directly to `tayt_user.user_profiles` violates `ADR-0009`'s `NOT NULL` 3NF–5NF fact-projection discipline as **Profile** grows to cover dietary, accessibility, and emergency-contact attributes.

How should **Tayt** partition platform-administered lifecycle facts, curated global reference catalogs, and optional user-owned **Profile** attributes across `tayt_admin`, `tayt_user`, Row-Level Security policies, and the dual runtime connection pools?

## Decision Drivers

- Preserve strict `NOT NULL` 3NF–5NF relational integrity (`ADR-0009`) and non-sequential UUIDv7 entity keys (`ADR-0011`) with zero nullable optional-attribute columns and zero boolean lifecycle flags.
- Enforce administrative write ownership in `tayt_admin` for account lifecycle facts (`user_onboarding_completions`) and global curated catalogs (`pronoun_presets`) while allowing `@Primary` `tayt_user` reads via `ADR-0006`'s explicit per-table `GRANT SELECT` opt-in.
- Prevent cross-user enumeration on user-scoped `tayt_admin` tables exposed for `tayt_user` `SELECT` by enforcing `ENABLE` and `FORCE ROW LEVEL SECURITY` scoped to transaction-local `tayt.current_user_id`.
- Keep all ongoing post-onboarding **Profile** reads and updates (`GET` / `PATCH /api/v1/users/{user}/profile`) and preset reads (`GET /api/v1/pronounPresets`) off the smaller `@AdminDatabase` HikariCP pool, reserving `@AdminDatabase` writes for administrative lifecycle transitions (`POST /api/v1/users/{user}:completeOnboarding`).

## Considered Options

- Place platform-administered lifecycle (`tayt_admin.user_onboarding_completions`, protected by `ENABLE` + `FORCE ROW LEVEL SECURITY` `FOR SELECT TO tayt_user` on `tayt.current_user_id`) and global reference (`tayt_admin.pronoun_presets`, UUIDv7 PK) tables in `tayt_admin` with explicit `GRANT SELECT ... TO tayt_user`, model optional user-editable **Profile** attributes as `1:0..1` `NOT NULL` tables in `tayt_user` (`user_profile_pronouns`, `user_profile_backgrounds`) under forced self-scoped RLS (deleting the row when cleared), execute lifecycle transitions atomically on `@AdminDatabase`, and execute all reads and ongoing **Profile** `PATCH` updates on `@Primary` `tayt_user`.
- Place `user_onboarding_completions` and `pronoun_presets` in `tayt_user` alongside `user_profile_pronouns` and `user_profile_backgrounds`, using `REVOKE INSERT, UPDATE, DELETE ... FROM tayt_user` to block userland mutations.
- Add nullable `pronouns`, `background`, and `onboarding_completed_at` columns directly onto `tayt_user.user_profiles` (or move all `pronoun_presets` and `user_onboarding_completions` reads onto `@AdminDatabase` with zero `GRANT SELECT` to `tayt_user`).

## Decision Outcome

Chosen option: "Place platform-administered lifecycle (`tayt_admin.user_onboarding_completions`, protected by `ENABLE` + `FORCE ROW LEVEL SECURITY` `FOR SELECT TO tayt_user` on `tayt.current_user_id`) and global reference (`tayt_admin.pronoun_presets`, UUIDv7 PK) tables in `tayt_admin` with explicit `GRANT SELECT ... TO tayt_user`, model optional user-editable **Profile** attributes as `1:0..1` `NOT NULL` tables in `tayt_user` (`user_profile_pronouns`, `user_profile_backgrounds`) under forced self-scoped RLS (deleting the row when cleared), execute lifecycle transitions atomically on `@AdminDatabase`, and execute all reads and ongoing **Profile** `PATCH` updates on `@Primary` `tayt_user`", because it aligns schema placement directly with administrative vs. userland write ownership (`ADR-0006`), guarantees `tayt_user` cannot forge lifecycle state or pollute global presets, prevents cross-tenant leakage via forced RLS, and preserves `NOT NULL` 3NF–5NF decomposition.

- **Read-Only `tayt_admin` Lifecycle & Reference Pattern**:
  - **User-Scoped Admin Lifecycle Tables** (starting with `tayt_admin.user_onboarding_completions (user_id, completed_at)`): Reside in `tayt_admin` (so `tayt_user` inherits zero write privileges from `V1` defaults), receive explicit `GRANT SELECT ON tayt_admin.<table> TO tayt_user`, and MUST enable both `ENABLE ROW LEVEL SECURITY` and `FORCE ROW LEVEL SECURITY` with `FOR ALL TO tayt, tayt_admin USING (true) WITH CHECK (true)` and `FOR SELECT TO tayt_user USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid)`.
  - **Global Curated Reference Tables** (starting with `tayt_admin.pronoun_presets (id, label, sort_order, created_at)` with UUIDv7 `id` and `sort_order` display ordering): Reside in `tayt_admin` and receive explicit `GRANT SELECT ON tayt_admin.<table> TO tayt_user` without per-user RLS (since every row is intentionally readable by any authenticated **User** while remaining immutable to `tayt_user`).
  - Authentication and session secret tables (`tayt_admin.oauth_providers`, `tayt_admin.oauth_identities`, `tayt_admin.oauth_authorization_requests`, `tayt_admin.user_sessions`) retain zero grants to `tayt_user`.
- **`1:0..1` `NOT NULL` Optional Profile Projections (`tayt_user`)**:
  - Optional user-owned **Profile** attributes (`tayt_user.user_profile_pronouns (user_id, pronouns, updated_at)` and `tayt_user.user_profile_backgrounds (user_id, background, updated_at)`) are decomposed into `1:0..1` `NOT NULL` tables keyed by `user_id REFERENCES tayt_user.users(id) ON DELETE CASCADE` with `length(btrim(...)) > 0` `CHECK` constraints and `ENABLE` + `FORCE ROW LEVEL SECURITY` (`FOR ALL TO tayt, tayt_admin`; `FOR ALL TO tayt_user` matching `tayt.current_user_id`).
  - Setting an optional attribute executes `INSERT ... ON CONFLICT (user_id) DO UPDATE`; clearing an optional attribute executes `DELETE FROM tayt_user.<projection> WHERE user_id = :userId` so blank strings and `NULL` values never exist at rest.
- **Dual-Pool Runtime Execution**:
  - `POST /api/v1/users/{user}:completeOnboarding` executes inside one `@AdminDatabase` (`AdminTransactionRunner`) transaction (`tayt_admin` holds DML on both `tayt_user.*` and `tayt_admin.*`), atomically applying initial **Profile** updates and `INSERT INTO tayt_admin.user_onboarding_completions ... ON CONFLICT (user_id) DO NOTHING`.
  - `GET /api/auth/session` account snapshot lookup, `GET /api/v1/users/{user}/profile`, `PATCH /api/v1/users/{user}/profile`, and `GET /api/v1/pronounPresets` (fronted by a bounded `Caffeine` cache in `:server`) execute exclusively on the `@Primary` `tayt_user` pool (`UserRlsTransactionRunner` for user-scoped queries).

### Consequences

- Good, because `GET /api/auth/session` resolves `onboardingCompleted` in a single `@Primary` `tayt_user` SQL query (`LEFT JOIN tayt_admin.user_onboarding_completions`) with zero extra `@AdminDatabase` round-trips.
- Good, because `tayt_user` cannot mutate `user_onboarding_completions` or `pronoun_presets`, cannot read another **User**'s `user_onboarding_completions` row, and cannot read any `tayt_admin.{oauth_*, user_sessions}` table.
- Good, because future optional **Profile** sections (dietary restrictions, accessibility needs, emergency contacts) can be added as independent `1:0..1` or `1:0..N` `NOT NULL` tables in `tayt_user` without altering `tayt_user.user_profiles` or introducing nullable columns.
- Bad, because reading a full `Profile` joins `tayt_user.user_profiles` with `LEFT JOIN`s across each `1:0..1` optional projection table (trivial PK-indexed lookups, but more SQL joins than a single wide nullable table).
- Bad, because any future user-scoped table in `tayt_admin` granted `SELECT` to `tayt_user` must remember to enable `FORCE ROW LEVEL SECURITY` so `tayt_user` cannot read rows across users.

### Confirmation

- `V3__add_profile_details_and_onboarding.sql` and `MigrationScriptContractTest` in `:migration` verify UUIDv7 `CHECK` constraints, `NOT NULL` non-blank constraints, `ENABLE` / `FORCE ROW LEVEL SECURITY`, and explicit `GRANT SELECT` statements.
- Unit tests in `:database` verify atomic `@AdminDatabase` onboarding completion commit/rollback and `@Primary` RLS `1:0..1` upsert/delete behavior.
- Cucumber + Testcontainers PostgreSQL 19 scenarios in `:integration` verify that `tayt_user` can `SELECT` `tayt_admin.pronoun_presets` and only its own `tayt_admin.user_onboarding_completions` row (seeing zero rows when `tayt.current_user_id` is unset), is denied DML on both `tayt_admin` tables, and remains completely denied on `tayt_admin.{oauth_*, user_sessions}`.

## Pros and Cons of the Options

### Administered lifecycle & preset tables in `tayt_admin` with opt-in `SELECT` (+ forced RLS on user-scoped rows) and `1:0..1` `NOT NULL` projections in `tayt_user`

Keep platform-administered facts and catalogs in `tayt_admin` with `GRANT SELECT` to `tayt_user` and keep user-editable optional **Profile** facts as `1:0..1` tables in `tayt_user`.

- Good, because schema membership (`tayt_admin` vs. `tayt_user`) immediately communicates which runtime role administers writes to the table (`ADR-0006`).
- Good, because `1:0..1` projection tables enforce `NOT NULL` and non-blank invariants purely in PostgreSQL DDL.
- Bad, because cross-schema foreign keys and `LEFT JOIN`s require explicit `tayt_admin.` and `tayt_user.` qualification in SQL.

### Place `user_onboarding_completions` and `pronoun_presets` in `tayt_user` with `REVOKE INSERT, UPDATE, DELETE FROM tayt_user`

Store all four new tables in `tayt_user` and revoke write privileges from `tayt_user` on the two admin-managed tables.

- Good, because all **Profile** and onboarding tables sit in a single PostgreSQL schema.
- Bad, because `V1` grants default DML on `tayt_user` to `tayt_user`, meaning forgetting an explicit `REVOKE` in a migration fails open to userland writes (whereas `tayt_admin` fails closed by default).

### Nullable columns on `tayt_user.user_profiles` or `@AdminDatabase`-only reads for presets and onboarding status

Add nullable `pronouns`, `background`, and `onboarding_completed_at` columns to `tayt_user.user_profiles` or query `tayt_admin` exclusively through `adminDataSource`.

- Good, because a single denormalized `user_profiles` row avoids `LEFT JOIN`s.
- Bad, because nullable optional columns violate `ADR-0009`'s 3NF–5NF standard, while routing session/preset reads to `@AdminDatabase` unnecessarily consumes the smaller administrative connection pool on routine userland traffic.

## More Information

- Related ADRs: `adr/0005-standalone-spring-free-flyway-migration-cli.md`, `adr/0006-three-tier-postgresql-role-and-schema-isolation.md`, `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md`, `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md`, `adr/0013-adopt-google-aip-resource-oriented-http-json-conventions-under-api-v1.md`
- Related change: `openspec/changes/add-user-onboarding-and-profile/design.md`
- Related specs: `openspec/changes/add-user-onboarding-and-profile/specs/database-migrations/spec.md`, `openspec/changes/add-user-onboarding-and-profile/specs/database-infrastructure/spec.md`
- Revisit trigger: When **Studio**-level configurable terminology (`DESIGN.md`) introduces per-**Studio** preset overrides alongside platform-wide `tayt_admin.pronoun_presets`, or when selective cross-**User** **Profile** sharing with **Organizers** during **Event** **Registration** introduces **Studio**/**Event**-scoped RLS `SELECT` policies on **Profile** projections.

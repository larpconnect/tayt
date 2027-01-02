# database-migrations Specification

## Purpose
Defines the standalone Spring-free `:migration` Flyway CLI application, pre-launch container migration execution with DDL credential scrubbing before `exec`-ing `:server`, and the declarative `V1` three-schema (`tayt`, `tayt_admin`, `tayt_user`) ownership and cross-schema privilege baseline for **Tayt**.

## Requirements

### Requirement: Standalone Spring-free `:migration` Flyway CLI application
The `:migration` application module (`org.larpconnect.tayt.migration`) SHALL apply `tayt-application`, remain free of `org.springframework..` dependencies, enforce **IOSP-Lite** and **Pure Factory Isolation**, and execute Flyway SQL migrations from `classpath:db/migration` as role `tayt` with history recorded in `tayt.flyway_schema_history` and fail-closed credential checks.

#### Scenario: Migration CLI applies pending Flyway migrations and records history in schema tayt
- **GIVEN** a reachable PostgreSQL 19+ `tayt` database with `NOSUPERUSER` role `tayt` provisioned and `TAYT_DATABASE_URL`, `TAYT_DATABASE_MIGRATION_USERNAME` (defaulting to `tayt`), and non-blank `TAYT_DATABASE_MIGRATION_PASSWORD` configured
- **WHEN** `org.larpconnect.tayt.migration.MigrationApplication` executes against an unmigrated database
- **THEN** Flyway creates schema `tayt` if absent, records applied versioned migrations in `tayt.flyway_schema_history`, applies `V1__initialize_schemas_and_privileges.sql`, `V2__create_identity_and_oauth_tables.sql`, `V3__add_profile_details_and_onboarding.sql`, `V4__add_user_session_factors.sql`, `V5__add_instance_admins_and_studios.sql`, `V6__add_studio_invites.sql`, and `V7__add_studio_requests.sql` in order, and exits with code `0`

#### Scenario: Migration CLI runs idempotently when all migrations are already applied
- **GIVEN** `MigrationApplication` has already applied all available versioned migrations to the target `tayt` database
- **WHEN** `MigrationApplication` executes a second time against the same database
- **THEN** Flyway validates existing checksums without re-executing applied versioned migrations and exits with code `0`

#### Scenario: Migration CLI fails closed when migration credentials are missing or blank
- **GIVEN** `TAYT_DATABASE_MIGRATION_PASSWORD` is unset or blank in the process environment
- **WHEN** `MigrationApplication` is invoked
- **THEN** the process terminates with a non-zero exit code before attempting a JDBC connection without logging any password value

#### Scenario: Migration CLI exits non-zero when PostgreSQL or migration execution fails
- **GIVEN** `TAYT_DATABASE_MIGRATION_PASSWORD` is provided, and PostgreSQL is unreachable after configured connection retries or a Flyway migration fails validation/execution
- **WHEN** `MigrationApplication` executes
- **THEN** the process logs the failure diagnostic without exposing credentials and exits with a non-zero status code

### Requirement: Pre-launch container migration execution and DDL credential scrubbing
The `docker/server/` runtime image SHALL package both `:migration` and `:server` distributions and execute an entrypoint script that runs `:migration` to completion first, aborts startup on migration failure, and unsets `TAYT_DATABASE_MIGRATION_PASSWORD` (and any migration-only environment variables) before `exec`-ing `:server` as PID 1.

#### Scenario: Server container runs `:migration` before launching `:server` and scrubs DDL credentials
- **GIVEN** the `compose.yaml` stack starts with healthy PostgreSQL and valid **Ephemeral Credential** values for `TAYT_DATABASE_SUPERUSER_PASSWORD`, `TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, and `TAYT_DATABASE_USER_PASSWORD`
- **WHEN** the `server` container entrypoint executes
- **THEN** `:migration` completes with exit code `0` before `:server` starts, the entrypoint unsets `TAYT_DATABASE_MIGRATION_PASSWORD` before `exec`-ing `:server` as PID 1 so `:server`'s process environment excludes `TAYT_DATABASE_MIGRATION_PASSWORD`, and `GET /healthz` reaches HTTP `200` `{"status": "UP"}`

#### Scenario: Server container aborts startup without launching `:server` if `:migration` fails
- **GIVEN** the `server` container entrypoint starts with an invalid `TAYT_DATABASE_MIGRATION_PASSWORD` or a failing Flyway execution
- **WHEN** `:migration` exits with a non-zero status code
- **THEN** the `server` container exits immediately with that non-zero status code without launching `:server`

### Requirement: Declarative V1 three-schema ownership and cross-schema privilege baseline
The `:migration` module SHALL ship a declarative `V1__initialize_schemas_and_privileges.sql` baseline creating schemas `tayt`, `tayt_admin`, and `tayt_user` owned by `tayt` with zero runtime DDL privileges, revoking `PUBLIC` `CREATE` on `public`, configuring default DML grants, and granting `USAGE`-only cross-schema visibility without test tables.

#### Scenario: V1 baseline establishes declarative schema ownership, default DML, and opt-in cross-schema visibility
- **GIVEN** `docker/database/` has initialized the `tayt` database with PostGIS and `NOSUPERUSER` `LOGIN` roles `tayt`, `tayt_admin`, and `tayt_user`
- **WHEN** `:migration` executes `V1__initialize_schemas_and_privileges.sql` as role `tayt`
- **THEN** `tayt` owns schemas `tayt`, `tayt_admin`, and `tayt_user`, `tayt_admin` holds default DML on `tayt_admin` and `tayt_user` plus `USAGE`-only on `tayt`, `tayt_user` holds default DML on `tayt_user` plus `USAGE`-only on `tayt` and `tayt_admin`, zero dummy or test tables are created, and both `tayt_user` and `tayt_admin` execute `SELECT 1` cleanly

### Requirement: Declarative V2 3NF-5NF identity, OIDC, session, and Row-Level Security schema
The `:migration` module SHALL ship `V2__create_identity_and_oauth_tables.sql` creating nine `NOT NULL` 3NF–5NF identity, email, **Profile**, OIDC, handshake, and session tables across `tayt_user` and `tayt_admin`, seeding Google in `tayt_admin.oauth_providers`, and enforcing `ENABLE` and `FORCE ROW LEVEL SECURITY` on all `tayt_user` identity tables.

#### Scenario: V2 migration creates 3NF-5NF identity and OIDC tables with relational integrity constraints
- **GIVEN** `V1__initialize_schemas_and_privileges.sql` has been applied to the `tayt` database
- **WHEN** `:migration` executes `V2__create_identity_and_oauth_tables.sql` as role `tayt`
- **THEN** PostgreSQL creates `tayt_user.users` (containing only internal UUIDv7 `id` PK, external UUIDv4 `public_id` `UNIQUE`, and `created_at` with `uuid_extract_version` `CHECK` constraints and zero provider or mutable profile columns), `tayt_user.user_profiles`, `tayt_user.user_emails` (UUIDv7 `id`, `UNIQUE (email)`, and `UNIQUE (user_id, id)`), `tayt_user.user_email_verifications`, and `tayt_user.user_primary_emails` (composite foreign key `(user_id, user_email_id) REFERENCES tayt_user.user_emails (user_id, id)`), plus `tayt_admin.oauth_providers` (UUIDv7 `id`, seeded with enabled `provider_key = 'google'`), `tayt_admin.oauth_identities` (UUIDv7 `id`, `UNIQUE (provider_id, subject)` referencing `tayt_user.users(id)`), `tayt_admin.oauth_authorization_requests` (including `browser_binding_hash BYTEA NOT NULL CHECK (octet_length(browser_binding_hash) = 32)` for Login CSRF correlation), and `tayt_admin.user_sessions` (referencing `tayt_user.users(id)`) with zero sequential columns (`SERIAL`, `BIGSERIAL`, or `GENERATED ... AS IDENTITY`) and zero nullable status columns

#### Scenario: Schema ACLs and Row-Level Security isolate tayt_admin secrets, cross-user tayt_user rows, and verified identity writes
- **GIVEN** `V2__create_identity_and_oauth_tables.sql` has been applied and two distinct **User** accounts exist in `tayt_user` and `tayt_admin`
- **WHEN** queries and write attempts execute as `tayt_admin` versus as `tayt_user` (both without `tayt.current_user_id` set and with `SET LOCAL tayt.current_user_id` set to the first **User**'s UUID)
- **THEN** `tayt_admin` can insert, update, delete, and query across both `tayt_admin.*` and `tayt_user.*` (satisfying first-login registration and `tayt`-owned cross-schema foreign-key triggers despite `NOBYPASSRLS`), `tayt_user` is denied table access to every `tayt_admin.*` table, `tayt_user` has `FOR SELECT`-only RLS policies paired with explicit `REVOKE INSERT, UPDATE, DELETE` on `tayt_user.users`, `tayt_user.user_emails`, and `tayt_user.user_email_verifications` (preventing in-place email mutation while keeping own-user `user_profiles` and `user_primary_emails` writable via RLS), `tayt_user` sees zero rows in `tayt_user.*` when `tayt.current_user_id` is unset, and `tayt_user` sees only the first **User**'s rows when `tayt.current_user_id` is set to that **User**'s UUID

### Requirement: Declarative V3 3NF-5NF onboarding lifecycle, pronoun preset catalog, and optional Profile projection schema
The `:migration` module SHALL ship `V3__add_profile_details_and_onboarding.sql` creating `tayt_admin.user_onboarding_completions`, `tayt_admin.pronoun_presets` (eight seeded presets), `tayt_user.user_profile_pronouns`, and `tayt_user.user_profile_backgrounds` as `NOT NULL` 3NF–5NF tables with zero sequential IDs, opt-in `SELECT` grants to `tayt_user`, and forced Row-Level Security on all user-scoped tables.

#### Scenario: V3 migration creates 3NF-5NF onboarding, preset, and optional Profile tables with eight seeded pronoun presets
- **GIVEN** `V1__initialize_schemas_and_privileges.sql` and `V2__create_identity_and_oauth_tables.sql` have been applied to the `tayt` database
- **WHEN** `:migration` executes `V3__add_profile_details_and_onboarding.sql` as role `tayt`
- **THEN** PostgreSQL creates `tayt_admin.user_onboarding_completions` (`user_id UUID PRIMARY KEY REFERENCES tayt_user.users(id) ON DELETE CASCADE`, `completed_at TIMESTAMPTZ NOT NULL`), `tayt_admin.pronoun_presets` (UUIDv7 `id` PK with `uuid_extract_version(id) = 7` `CHECK`, trimmed non-blank `label TEXT NOT NULL UNIQUE`, `sort_order INTEGER NOT NULL UNIQUE`, `created_at TIMESTAMPTZ NOT NULL`, seeded with `he/him`, `she/her`, `they/them`, `she/they`, `he/they`, `xe/xem/xyr`, `ask`, and `any` in `sort_order` `1..8`), `tayt_user.user_profile_pronouns` (`user_id` PK referencing `tayt_user.users(id) ON DELETE CASCADE`, non-blank `pronouns TEXT NOT NULL`, `updated_at TIMESTAMPTZ NOT NULL`), and `tayt_user.user_profile_backgrounds` (`user_id` PK referencing `tayt_user.users(id) ON DELETE CASCADE`, non-blank `background TEXT NOT NULL`, `updated_at TIMESTAMPTZ NOT NULL`) with zero sequential primary keys and zero nullable columns

#### Scenario: Cross-schema SELECT grants and forced Row-Level Security isolate onboarding completions and optional Profile projections
- **GIVEN** `V3__add_profile_details_and_onboarding.sql` has been applied and two distinct **User** accounts exist with onboarding completions, pronouns, and backgrounds
- **WHEN** queries and write attempts execute as `tayt_user` (both without `tayt.current_user_id` set and with `SET LOCAL tayt.current_user_id` set to the first **User**'s UUID)
- **THEN** `tayt_user` can `SELECT` the eight rows of `tayt_admin.pronoun_presets` while `INSERT`, `UPDATE`, and `DELETE` on `tayt_admin.pronoun_presets` and `tayt_admin.user_onboarding_completions` are denied, `tayt_user` continues receiving permission denied on `tayt_admin.oauth_providers`, `tayt_admin.oauth_identities`, `tayt_admin.oauth_authorization_requests`, and `tayt_admin.user_sessions`, `tayt_user` sees zero rows in `tayt_admin.user_onboarding_completions`, `tayt_user.user_profile_pronouns`, and `tayt_user.user_profile_backgrounds` when `tayt.current_user_id` is unset, and `tayt_user` reads only the first **User**'s completion row and reads/writes only the first **User**'s pronoun and background rows when `tayt.current_user_id` is set to that **User**'s UUID

### Requirement: Declarative V4 3NF-5NF session factor authority persistence schema
The `:migration` module SHALL ship `V4__add_user_session_factors.sql` creating `tayt_admin.user_session_factors` as a `NOT NULL` 3NF–5NF child table of `tayt_admin.user_sessions` (`ON DELETE CASCADE`) storing completed authentication factor identifiers and `issued_at` timestamps with zero sequential IDs, zero nullable columns, and zero table privileges granted to `tayt_user`.

#### Scenario: V4 migration creates tayt_admin.user_session_factors with cascading session FK and non-blank factor constraints
- **GIVEN** `V1__initialize_schemas_and_privileges.sql`, `V2__create_identity_and_oauth_tables.sql`, and `V3__add_profile_details_and_onboarding.sql` have been applied to the `tayt` database
- **WHEN** `:migration` executes `V4__add_user_session_factors.sql` as role `tayt`
- **THEN** PostgreSQL creates `tayt_admin.user_session_factors` (`token_hash BYTEA NOT NULL REFERENCES tayt_admin.user_sessions (token_hash) ON DELETE CASCADE`, `factor TEXT NOT NULL`, `issued_at TIMESTAMPTZ NOT NULL`, `PRIMARY KEY (token_hash, factor)`) enforcing `octet_length(token_hash) = 32` and `factor = btrim(factor) AND length(factor) > 0 AND length(factor) <= 100` `CHECK` constraints with zero sequential primary keys and zero nullable columns

#### Scenario: tayt_user is denied access to tayt_admin.user_session_factors while session deletion cascades factor rows
- **GIVEN** `V4__add_user_session_factors.sql` has been applied and `tayt_admin` has inserted a `tayt_admin.user_sessions` row and a corresponding `tayt_admin.user_session_factors` row
- **WHEN** `tayt_user` attempts to `SELECT`, `INSERT`, `UPDATE`, or `DELETE` on `tayt_admin.user_session_factors`, and `tayt_admin` subsequently deletes the parent row from `tayt_admin.user_sessions`
- **THEN** PostgreSQL denies every `tayt_user` operation on `tayt_admin.user_session_factors` with permission denied, and deleting the parent `tayt_admin.user_sessions` row automatically removes its `tayt_admin.user_session_factors` rows

### Requirement: Declarative V5 3NF-5NF Instance Admin and Studio onboarding schema
The `:migration` module SHALL ship `V5__add_instance_admins_and_studios.sql` creating `tayt_admin.instance_admins`, `tayt_user.studios`, `tayt_user.studio_descriptions`, and `tayt_user.studio_admins` as `NOT NULL` 3NF–5NF tables with UUIDv7/UUIDv4 `CHECK` constraints, non-UUID `[a-z]` kebab-case **Alias** guards, opt-in `SELECT` on `tayt_admin.instance_admins` for `tayt_user`, and forced Row-Level Security on all four tables.

#### Scenario: V5 migration creates Instance Admin and Studio tables with UUIDv7/UUIDv4 and non-UUID Alias constraints
- **GIVEN** `V1` through `V4` have been applied to the `tayt` database
- **WHEN** `:migration` executes `V5__add_instance_admins_and_studios.sql` as role `tayt`
- **THEN** PostgreSQL creates `tayt_admin.instance_admins` (`user_id UUID PRIMARY KEY REFERENCES tayt_user.users(id) ON DELETE CASCADE`, `granted_at TIMESTAMPTZ NOT NULL`), `tayt_user.studios` (UUIDv7 `id` PK with `uuid_extract_version(id) = 7`, UUIDv4 `public_id` `UNIQUE` with `uuid_extract_version(public_id) = 4`, trimmed single-line `display_name` `1..120` chars without control characters, `UNIQUE` `alias` `3..63` chars matching `^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$`, excluding reserved route tokens, and explicitly rejecting `^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$` and `^[0-9a-f]{32}$` UUID shapes, `created_at TIMESTAMPTZ NOT NULL`, `updated_at TIMESTAMPTZ NOT NULL`), `tayt_user.studio_descriptions` (`studio_id UUID PRIMARY KEY REFERENCES tayt_user.studios(id) ON DELETE CASCADE`, non-blank `\n`-normalized `description` `<= 2000` chars without `\r` or disallowed control characters, `updated_at TIMESTAMPTZ NOT NULL`), and `tayt_user.studio_admins` (`studio_id`, `user_id`, `granted_at`, `PRIMARY KEY (studio_id, user_id)`) with zero sequential columns and zero nullable columns

#### Scenario: V5 Row-Level Security and table grants enforce fail-closed userland reads and forbid direct tayt_user Studio writes
- **GIVEN** `V5__add_instance_admins_and_studios.sql` has been applied and two **Users** exist (where the first **User** is an **Instance Admin** and owns one **Studio**, and the second **User** owns a different **Studio**)
- **WHEN** queries and DML statements execute as `tayt_user` without `tayt.current_user_id` set and with `SET LOCAL tayt.current_user_id` set to the second **User**'s UUID
- **THEN** `tayt_user` is denied `INSERT`, `UPDATE`, and `DELETE` on `tayt_admin.instance_admins`, `tayt_user.studios`, `tayt_user.studio_descriptions`, and `tayt_user.studio_admins`, `tayt_user` sees zero rows across all four tables when `tayt.current_user_id` is unset and fails closed on malformed non-UUID `tayt.current_user_id` values via `::uuid` cast, and when `tayt.current_user_id` is set to the second **User**'s UUID `tayt_user` can `SELECT` both directory **Studios** and their `studio_descriptions`, sees zero rows in `tayt_admin.instance_admins`, and sees only the second **User**'s own row in `tayt_user.studio_admins` without infinite RLS policy recursion

### Requirement: Declarative V6 3NF-5NF Studio magic-link invite schema in tayt_admin
The `:migration` module SHALL ship `V6__add_studio_invites.sql` creating `tayt_admin.studio_invites`, `tayt_admin.studio_invite_email_restrictions`, `tayt_admin.studio_invite_labels`, `tayt_admin.studio_invite_redemptions`, and `tayt_admin.studio_invite_revocations` as `NOT NULL` 3NF–5NF tables with UUIDv7, `SHA-256` digest, `< 256`-character label, and lifecycle `CHECK` constraints, forced `TO tayt, tayt_admin` Row-Level Security, and zero `tayt_user` table privileges.

#### Scenario: V6 migration creates 3NF-5NF Studio invite and 1:0..1 constraint/lifecycle tables with relational invariants
- **GIVEN** `V1` through `V5` have been applied to the `tayt` database
- **WHEN** `:migration` executes `V6__add_studio_invites.sql` as role `tayt`
- **THEN** PostgreSQL creates `tayt_admin.studio_invites` (UUIDv7 `id` PK with `uuid_extract_version(id) IS NOT DISTINCT FROM 7`, `token_sha256 BYTEA NOT NULL UNIQUE` with `octet_length(token_sha256) = 32`, `created_by_user_id UUID NOT NULL REFERENCES tayt_user.users(id) ON DELETE RESTRICT`, `created_at TIMESTAMPTZ NOT NULL`, `expires_at TIMESTAMPTZ NOT NULL` with `expires_at > created_at`, and `(created_at DESC, id DESC)` index), `tayt_admin.studio_invite_email_restrictions` (`invite_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_invites(id) ON DELETE CASCADE`, normalized lowercase non-blank `email TEXT NOT NULL` without control characters), `tayt_admin.studio_invite_labels` (`invite_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_invites(id) ON DELETE CASCADE`, trimmed single-line `label TEXT NOT NULL` of length `1..255` characters and free of control characters), `tayt_admin.studio_invite_redemptions` (`invite_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_invites(id) ON DELETE CASCADE`, `studio_id UUID NOT NULL UNIQUE REFERENCES tayt_user.studios(id) ON DELETE RESTRICT`, `redeemed_by_user_id UUID NOT NULL REFERENCES tayt_user.users(id) ON DELETE RESTRICT`, `redeemed_at TIMESTAMPTZ NOT NULL`), and `tayt_admin.studio_invite_revocations` (`invite_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_invites(id) ON DELETE CASCADE`, `revoked_by_user_id UUID NOT NULL REFERENCES tayt_user.users(id) ON DELETE RESTRICT`, `revoked_at TIMESTAMPTZ NOT NULL`) with zero sequential columns and zero nullable columns

#### Scenario: V6 isolates all Studio invite tables from tayt_user while enforcing forced Row-Level Security for tayt and tayt_admin
- **GIVEN** `V6__add_studio_invites.sql` has been applied and `tayt_admin` has inserted rows across `tayt_admin.studio_invites` and its `1:0..1` child tables
- **WHEN** `tayt_user` attempts `SELECT`, `INSERT`, `UPDATE`, or `DELETE` against any of the five `tayt_admin.studio_invite*` tables (with or without `tayt.current_user_id` set)
- **THEN** PostgreSQL denies every `tayt_user` statement with permission denied while `tayt` and `tayt_admin` retain full DML access under `ENABLE` and `FORCE ROW LEVEL SECURITY`

### Requirement: Declarative V7 3NF-5NF Studio approval workflow, cross-table Alias reservation, and dual-visibility moderation schema
The `:migration` module SHALL ship `V7__add_studio_requests.sql` creating `tayt_admin.reserved_studio_aliases` and eleven `NOT NULL` 3NF–5NF `tayt_admin.studio_request*` tables with `ON DELETE RESTRICT` audit FKs, granting own-row `FOR SELECT TO tayt_user` forced RLS on requester-readable tables while denying `tayt_user` access to `reserved_studio_aliases`, moderator actor tables, and private rejection reasons.

#### Scenario: V7 migration creates 3NF-5NF Studio request, cross-table Alias reservation, and dual-reason moderation tables with relational invariants
- **GIVEN** `V1` through `V6` have been applied to the `tayt` database
- **WHEN** `:migration` executes `V7__add_studio_requests.sql` as role `tayt`
- **THEN** PostgreSQL creates `tayt_admin.reserved_studio_aliases` (`alias TEXT PRIMARY KEY` enforcing the non-UUID `[a-z]` kebab-case `3..63` `CHECK`, backfilled from `tayt_user.studios` and referenced by `tayt_user.studios (alias) ON DELETE RESTRICT` and `tayt_admin.studio_request_open_aliases (alias) ON DELETE RESTRICT`), `tayt_admin.studio_requests` (UUIDv7 `id` PK, `requested_by_user_id UUID NOT NULL REFERENCES tayt_user.users(id) ON DELETE RESTRICT`, `display_name` `1..120`, `requested_alias`, `created_at`), `studio_request_descriptions` (`<= 2000` chars), `studio_request_notes` (`<= 1000` chars), `studio_request_open_aliases` (`request_id` PK, `alias UNIQUE`), `studio_request_approvals` (`request_id` PK, `studio_id UNIQUE REFERENCES tayt_user.studios(id) ON DELETE RESTRICT`, `approved_at`), `studio_request_approval_actors` (`request_id` PK, `approved_by_user_id REFERENCES tayt_user.users(id) ON DELETE RESTRICT`), `studio_request_rejections` (`request_id` PK, `rejected_at`), `studio_request_rejection_actors` (`request_id` PK, `rejected_by_user_id REFERENCES tayt_user.users(id) ON DELETE RESTRICT`), `studio_request_shared_rejection_reasons` (`<= 500` chars), `studio_request_private_rejection_reasons` (`<= 1000` chars), and `studio_request_cancellations` (`request_id` PK, `cancelled_at`) with zero sequential columns and zero nullable columns

#### Scenario: V7 enforces own-row userland SELECT on requester-visible tables while isolating private rejection reasons and moderator identities in tayt_admin
- **GIVEN** `V7__add_studio_requests.sql` has been applied and two **Users** exist alongside an **Instance Admin** who rejected the first **User**'s request with both a `shared_reason` and a `private_reason`
- **WHEN** queries and DML statements execute as `tayt_user` without `tayt.current_user_id` set, with `tayt.current_user_id` set to the first **User**, and with `tayt.current_user_id` set to the second **User**
- **THEN** `tayt_user` is denied all `INSERT`, `UPDATE`, and `DELETE` across every `V7` table, `tayt_user` is denied `SELECT` with permission denied on `tayt_admin.reserved_studio_aliases`, `tayt_admin.studio_request_approval_actors`, `tayt_admin.studio_request_rejection_actors`, and `tayt_admin.studio_request_private_rejection_reasons` regardless of `tayt.current_user_id`, `tayt_user` sees zero rows across the eight requester-readable `studio_request*` tables when `tayt.current_user_id` is unset or set to the second **User**, and when set to the first **User** `tayt_user` can `SELECT` only the first **User**'s own request and its `shared_reason`

## ADDED Requirements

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

## MODIFIED Requirements

### Requirement: Standalone Spring-free `:migration` Flyway CLI application
The `:migration` application module (`org.larpconnect.tayt.migration`) SHALL apply `tayt-application`, remain free of `org.springframework..` dependencies, enforce **IOSP-Lite** and **Pure Factory Isolation**, and execute Flyway SQL migrations from `classpath:db/migration` as role `tayt` with history recorded in `tayt.flyway_schema_history` and fail-closed credential checks.

#### Scenario: Migration CLI applies pending Flyway migrations and records history in schema tayt
- **GIVEN** a reachable PostgreSQL 19+ `tayt` database with `NOSUPERUSER` role `tayt` provisioned and `TAYT_DATABASE_URL`, `TAYT_DATABASE_MIGRATION_USERNAME` (defaulting to `tayt`), and non-blank `TAYT_DATABASE_MIGRATION_PASSWORD` configured
- **WHEN** `org.larpconnect.tayt.migration.MigrationApplication` executes against an unmigrated database
- **THEN** Flyway creates schema `tayt` if absent, records applied versioned migrations in `tayt.flyway_schema_history`, applies `V1__initialize_schemas_and_privileges.sql`, `V2__create_identity_and_oauth_tables.sql`, `V3__add_profile_details_and_onboarding.sql`, `V4__add_user_session_factors.sql`, `V5__add_instance_admins_and_studios.sql`, and `V6__add_studio_invites.sql` in order, and exits with code `0`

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

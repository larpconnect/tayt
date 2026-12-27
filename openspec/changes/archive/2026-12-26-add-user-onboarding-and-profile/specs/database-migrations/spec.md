## MODIFIED Requirements

### Requirement: Standalone Spring-free `:migration` Flyway CLI application
The `:migration` application module (`org.larpconnect.tayt.migration`) SHALL apply `tayt-application`, remain free of `org.springframework..` dependencies, enforce **IOSP-Lite** and **Pure Factory Isolation**, and execute Flyway SQL migrations from `classpath:db/migration` as role `tayt` with history recorded in `tayt.flyway_schema_history` and fail-closed credential checks.

#### Scenario: Migration CLI applies pending Flyway migrations and records history in schema tayt
- **GIVEN** a reachable PostgreSQL 19+ `tayt` database with `NOSUPERUSER` role `tayt` provisioned and `TAYT_DATABASE_URL`, `TAYT_DATABASE_MIGRATION_USERNAME` (defaulting to `tayt`), and non-blank `TAYT_DATABASE_MIGRATION_PASSWORD` configured
- **WHEN** `org.larpconnect.tayt.migration.MigrationApplication` executes against an unmigrated database
- **THEN** Flyway creates schema `tayt` if absent, records applied versioned migrations in `tayt.flyway_schema_history`, applies `V1__initialize_schemas_and_privileges.sql`, `V2__create_identity_and_oauth_tables.sql`, and `V3__add_profile_details_and_onboarding.sql` in order, and exits with code `0`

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

## ADDED Requirements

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

## ADDED Requirements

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

## MODIFIED Requirements

### Requirement: Standalone Spring-free `:migration` Flyway CLI application
The `:migration` application module (`org.larpconnect.tayt.migration`) SHALL apply `tayt-application`, remain free of `org.springframework..` dependencies, enforce **IOSP-Lite** and **Pure Factory Isolation**, and execute Flyway SQL migrations from `classpath:db/migration` as role `tayt` with history recorded in `tayt.flyway_schema_history` and fail-closed credential checks.

#### Scenario: Migration CLI applies pending Flyway migrations and records history in schema tayt
- **GIVEN** a reachable PostgreSQL 19+ `tayt` database with `NOSUPERUSER` role `tayt` provisioned and `TAYT_DATABASE_URL`, `TAYT_DATABASE_MIGRATION_USERNAME` (defaulting to `tayt`), and non-blank `TAYT_DATABASE_MIGRATION_PASSWORD` configured
- **WHEN** `org.larpconnect.tayt.migration.MigrationApplication` executes against an unmigrated database
- **THEN** Flyway creates schema `tayt` if absent, records applied versioned migrations in `tayt.flyway_schema_history`, applies `V1__initialize_schemas_and_privileges.sql`, `V2__create_identity_and_oauth_tables.sql`, `V3__add_profile_details_and_onboarding.sql`, `V4__add_user_session_factors.sql`, and `V5__add_instance_admins_and_studios.sql` in order, and exits with code `0`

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

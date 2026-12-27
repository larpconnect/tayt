## ADDED Requirements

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

## MODIFIED Requirements

### Requirement: Standalone Spring-free `:migration` Flyway CLI application
The `:migration` application module (`org.larpconnect.tayt.migration`) SHALL apply `tayt-application`, remain free of `org.springframework..` dependencies, enforce **IOSP-Lite** and **Pure Factory Isolation**, and execute Flyway SQL migrations from `classpath:db/migration` as role `tayt` with history recorded in `tayt.flyway_schema_history` and fail-closed credential checks.

#### Scenario: Migration CLI applies pending Flyway migrations and records history in schema tayt
- **GIVEN** a reachable PostgreSQL 19+ `tayt` database with `NOSUPERUSER` role `tayt` provisioned and `TAYT_DATABASE_URL`, `TAYT_DATABASE_MIGRATION_USERNAME` (defaulting to `tayt`), and non-blank `TAYT_DATABASE_MIGRATION_PASSWORD` configured
- **WHEN** `org.larpconnect.tayt.migration.MigrationApplication` executes against an unmigrated database
- **THEN** Flyway creates schema `tayt` if absent, records applied versioned migrations in `tayt.flyway_schema_history`, applies `V1__initialize_schemas_and_privileges.sql`, `V2__create_identity_and_oauth_tables.sql`, `V3__add_profile_details_and_onboarding.sql`, and `V4__add_user_session_factors.sql` in order, and exits with code `0`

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

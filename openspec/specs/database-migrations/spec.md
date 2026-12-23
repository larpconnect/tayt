# database-migrations Specification

## Purpose
Defines the standalone Spring-free `:migration` Flyway CLI application, pre-launch container migration execution with DDL credential scrubbing before `exec`-ing `:server`, and the declarative `V1` three-schema (`tayt`, `tayt_admin`, `tayt_user`) ownership and cross-schema privilege baseline for **Tayt**.

## Requirements

### Requirement: Standalone Spring-free `:migration` Flyway CLI application
The `:migration` application module (`org.larpconnect.tayt.migration`) SHALL apply `tayt-application`, remain free of `org.springframework..` dependencies, enforce **IOSP-Lite** and **Pure Factory Isolation**, and execute Flyway SQL migrations from `classpath:db/migration` as role `tayt` with history recorded in `tayt.flyway_schema_history` and fail-closed credential checks.

#### Scenario: Migration CLI applies pending Flyway migrations and records history in schema tayt
- **GIVEN** a reachable PostgreSQL 19+ `tayt` database with `NOSUPERUSER` role `tayt` provisioned and `TAYT_DATABASE_URL`, `TAYT_DATABASE_MIGRATION_USERNAME` (defaulting to `tayt`), and non-blank `TAYT_DATABASE_MIGRATION_PASSWORD` configured
- **WHEN** `org.larpconnect.tayt.migration.MigrationApplication` executes against an unmigrated database
- **THEN** Flyway creates schema `tayt` if absent, records applied versioned migrations in `tayt.flyway_schema_history`, applies `V1__initialize_schemas_and_privileges.sql`, and exits with code `0`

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

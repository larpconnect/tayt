## ADDED Requirements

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

## MODIFIED Requirements

### Requirement: Standalone Spring-free `:migration` Flyway CLI application
The `:migration` application module (`org.larpconnect.tayt.migration`) SHALL apply `tayt-application`, remain free of `org.springframework..` dependencies, enforce **IOSP-Lite** and **Pure Factory Isolation**, and execute Flyway SQL migrations from `classpath:db/migration` as role `tayt` with history recorded in `tayt.flyway_schema_history` and fail-closed credential checks.

#### Scenario: Migration CLI applies pending Flyway migrations and records history in schema tayt
- **GIVEN** a reachable PostgreSQL 19+ `tayt` database with `NOSUPERUSER` role `tayt` provisioned and `TAYT_DATABASE_URL`, `TAYT_DATABASE_MIGRATION_USERNAME` (defaulting to `tayt`), and non-blank `TAYT_DATABASE_MIGRATION_PASSWORD` configured
- **WHEN** `org.larpconnect.tayt.migration.MigrationApplication` executes against an unmigrated database
- **THEN** Flyway creates schema `tayt` if absent, records applied versioned migrations in `tayt.flyway_schema_history`, applies `V1__initialize_schemas_and_privileges.sql` and `V2__create_identity_and_oauth_tables.sql` in order, and exits with code `0`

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

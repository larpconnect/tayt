## ADDED Requirements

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

## MODIFIED Requirements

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

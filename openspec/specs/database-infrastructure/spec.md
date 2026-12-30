# database-infrastructure Specification

## Purpose
Defines the multi-architecture PostgreSQL 19 and PostGIS container runtime, fail-closed database credential hygiene, the explicit `:database` **Module Configuration** (`SELECT 1` JDBC health probe), and readiness-scoped database health evaluation without **Liveness Probe** restart coupling for **Tayt**.

## Requirements

### Requirement: Multi-architecture PostgreSQL 19, PostGIS, and three-role container runtime
The repository SHALL define a multi-architecture `docker/database/` image (`postgres:19.0-trixie` + `postgresql-19-postgis-3`) auto-enabling PostGIS and provisioning `NOSUPERUSER` `LOGIN` roles `tayt`, `tayt_admin`, and `tayt_user`, wired as an internal-only `database` service mounted at `/var/lib/postgresql` with four fail-closed role password variables.

#### Scenario: Database container initializes PostgreSQL 19+, PostGIS, and three non-superuser application roles
- **GIVEN** the `compose.yaml` stack starts with distinct runtime **Ephemeral Credential** values for `TAYT_DATABASE_SUPERUSER_PASSWORD`, `TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, and `TAYT_DATABASE_USER_PASSWORD`
- **WHEN** the `database` service completes initialization and accepts connections on the internal Compose network
- **THEN** the running engine reports PostgreSQL major version `19` or higher, `SELECT PostGIS_Version()` succeeds against the initialized `tayt` database, and roles `tayt` (database owner), `tayt_admin`, and `tayt_user` authenticate with their respective credentials with `NOSUPERUSER NOCREATEDB NOCREATEROLE` and role `search_path` defaulted to `<own_schema>, public`

#### Scenario: Compose configuration fails closed when any required role password variable is missing or empty
- **GIVEN** any of `TAYT_DATABASE_SUPERUSER_PASSWORD`, `TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, or `TAYT_DATABASE_USER_PASSWORD` is unset or empty in the invoking environment
- **WHEN** `docker compose config` or `docker compose up` evaluates `compose.yaml`
- **THEN** Compose interpolation fails immediately referencing the missing password variable rather than falling back to a default or hardcoded password

#### Scenario: Database service publishes no host-reachable ports and isolates superuser credentials
- **GIVEN** the `compose.yaml` stack is running with `haproxy`, `server`, and `database`
- **WHEN** container port bindings and `compose.yaml` environment bindings are inspected
- **THEN** `database` listens on port `5432` exclusively inside the internal network, publishes zero ports to the host, and `TAYT_DATABASE_SUPERUSER_PASSWORD` is passed only to `database` and never to `server`

### Requirement: Explicit `:database` Module Configuration, dual runtime DataSource pools, and dual SELECT 1 JDBC health probe
The `:database` module (`org.larpconnect.tayt.database`) SHALL expose one `@Configuration(proxyBeanMethods = false)` **Module Configuration** (`DatabaseModuleConfiguration`) imported by `:server`, binding `tayt.database.*` (`Duration` timeouts, zero `@Value`) via `@EnableConfigurationProperties` `record`s and wiring `@Primary` `tayt_user` and `@AdminDatabase` `tayt_admin` lazy `DataSource` and `JdbcClient` beans plus a dual-pool `SELECT 1` health indicator.

#### Scenario: Healthy database probe reports UP when SELECT 1 succeeds
- **GIVEN** `DatabaseModuleConfiguration` is active with `tayt.database.*` bound via `@EnableConfigurationProperties` and both the primary `tayt_user` `DataSource` pool and the secondary `tayt_admin` `DataSource` pool execute `SELECT 1` returning `1`
- **WHEN** the `:database` health indicator is evaluated
- **THEN** the indicator reports status `UP`

#### Scenario: Unreachable or anomalous database probe outcome reports DOWN
- **GIVEN** `DatabaseModuleConfiguration` is active and executing `SELECT 1` throws a SQL/connectivity error or returns an unexpected result on either the `tayt_user` pool or the `tayt_admin` pool
- **WHEN** the `:database` health indicator is evaluated
- **THEN** the indicator reports status `DOWN` without leaking SQL details or throwing an uncaught exception to callers

#### Scenario: Server starts cleanly when PostgreSQL is not yet accepting connections
- **GIVEN** `:server` starts with both `tayt_user` and `tayt_admin` pools wrapped in `LazyConnectionDataSourceProxy` and `tayt.database.hikari.initialization-fail-timeout-ms` set to `-1` while PostgreSQL is temporarily unavailable
- **WHEN** the Spring application context refreshes
- **THEN** `:server` completes startup without aborting process initialization and reports HTTP `500` `{"status": "DOWN"}` on `GET /healthz` until `SELECT 1` succeeds on both pools

### Requirement: Readiness-scoped database health evaluation without liveness restart coupling
The `:server` application SHALL disable duplicate auto-configured `db` health checks (`management.health.db.enabled=false`) and include the dual-pool `:database` `SELECT 1` health contributor in public `GET /healthz` and `:8081/actuator/health/readiness` (**Readiness Probe**) while excluding it from `:8081/actuator/health/liveness` (**Liveness Probe**) on the **Internal Management Port**.

#### Scenario: Live database outage turns /healthz to 500 DOWN and readiness to 503 while liveness stays 200
- **GIVEN** the Compose stack is healthy and returning HTTP `200` `{"status": "UP"}` on `GET /healthz`
- **WHEN** the `database` container stops while `haproxy` and `server` remain running
- **THEN** `GET /healthz` through the **Front Door Proxy** returns HTTP `500` with `Content-Type: application/json` and exact body `{"status": "DOWN"}` conforming to `openapi.json`, `:8081/actuator/health/readiness` returns HTTP `503`, and `:8081/actuator/health/liveness` continues returning HTTP `200`

#### Scenario: Restarting the database restores 200 UP on /healthz and 200 on readiness automatically
- **GIVEN** `server` is reporting HTTP `500` `{"status": "DOWN"}` because the `database` container was stopped
- **WHEN** the `database` container starts again and begins accepting `SELECT 1` queries from both `tayt_user` and `tayt_admin`
- **THEN** `GET /healthz` through the **Front Door Proxy** automatically recovers to HTTP `200` with `Content-Type: application/json` and body `{"status": "UP"}` conforming to `openapi.json`, and `:8081/actuator/health/readiness` recovers to HTTP `200`

### Requirement: Dual TransactionTemplate runners and RLS session-context isolation in `:database`
The `:database` module (`DatabaseModuleConfiguration`) SHALL remain free of `org.springframework.security..` and expose `@AdminDatabase` and `@Primary` (`set_config('tayt.current_user_id', ?, true)`) `TransactionTemplate` runners alongside schema-qualified JDBC repositories for OIDC handshakes, **User** registration/onboarding, sessions and `user_session_factors`, `instance_admins`, `pronoun_presets`, RLS **Profile** operations, **Studio** invites, and **Studio** creation/queries.

#### Scenario: Admin transaction runner atomically commits or rolls back multi-table User registration on adminDataSource
- **GIVEN** `DatabaseModuleConfiguration` wires the `@AdminDatabase` transaction runner to `adminDataSource` (`tayt_admin`)
- **WHEN** a new-**User** registration operation inserts across `tayt_user.users`, `tayt_user.user_profiles`, `tayt_user.user_emails`, `tayt_user.user_email_verifications`, `tayt_user.user_primary_emails`, `tayt_admin.oauth_identities`, `tayt_admin.user_sessions`, and `tayt_admin.user_session_factors` using schema-qualified SQL
- **THEN** all statements execute within a single `adminDataSource` JDBC transaction (independently of `tayt_admin`'s `tayt_admin, public` `search_path`), committing all rows together on success and rolling back every row if any constraint or statement fails

#### Scenario: Active session lookup resolves User identifiers and persisted factor grants on adminDataSource
- **GIVEN** an unexpired session `token_hash` exists in `tayt_admin.user_sessions` linked to `tayt_user.users (id, public_id)` and one or more rows in `tayt_admin.user_session_factors`
- **WHEN** the `@AdminDatabase` auth repository queries the active session by `token_hash` and current UTC timestamp
- **THEN** `:database` returns the internal UUIDv7 `UserId`, external UUIDv4 `PublicUserId`, session lifecycle timestamps, and immutable list of persisted `(factor, issued_at)` records without importing `org.springframework.security..`, and returns empty when the session is missing or expired

#### Scenario: Admin transaction runner atomically commits onboarding completion across tayt_user Profile tables and tayt_admin.user_onboarding_completions
- **GIVEN** `DatabaseModuleConfiguration` wires the `@AdminDatabase` transaction runner to `adminDataSource` (`tayt_admin`)
- **WHEN** an onboarding-completion operation updates `tayt_user.user_profiles`, upserts or deletes `tayt_user.user_profile_pronouns` and `tayt_user.user_profile_backgrounds`, and executes `INSERT INTO tayt_admin.user_onboarding_completions ... ON CONFLICT (user_id) DO NOTHING`
- **THEN** all cross-schema statements execute atomically within one `adminDataSource` transaction, rolling back **Profile** mutations if recording `tayt_admin.user_onboarding_completions` fails

#### Scenario: Admin transaction runner reconciles Instance Admins and serializes Studio creation quota checks via SELECT FOR NO KEY UPDATE
- **GIVEN** `DatabaseModuleConfiguration` wires `InstanceAdminRepository`, `StudioInviteRepository`, and `StudioRepository` to the `@AdminDatabase` transaction runner on `adminDataSource` (`tayt_admin`)
- **WHEN** `InstanceAdminRepository` reconciles verified emails into `tayt_admin.instance_admins` (`ON CONFLICT (user_id) DO NOTHING`), `StudioInviteRepository` mints/lists/revokes/inspects `tayt_admin.studio_invites`, or `StudioRepository` creates a **Studio** by locking `SELECT id FROM tayt_user.users WHERE id = ? FOR NO KEY UPDATE` (and, when redeeming an invite, locking `SELECT ... FROM tayt_admin.studio_invites WHERE token_sha256 = ? FOR NO KEY UPDATE` to verify unrevoked, unredeemed, unexpired, and optional `restrictedEmail` state) before inserting across `tayt_user.studios`, optional `tayt_user.studio_descriptions`, `tayt_user.studio_admins`, and optional `tayt_admin.studio_invite_redemptions`
- **THEN** all statements execute atomically in a single `adminDataSource` transaction, serializing concurrent self-serve quota checks and single-use invite redemptions while remaining compatible with PostgreSQL `FOR KEY SHARE` foreign-key checks and rolling back every **Studio** and redemption row if any check, duplicate-**Alias** constraint, or child insert fails

#### Scenario: Userland RLS transaction runner scopes queries to transaction-local current_user_id without pool leakage
- **GIVEN** `DatabaseModuleConfiguration` wires the `@Primary` userland RLS transaction runner to `userDataSource` (`tayt_user`)
- **WHEN** a userland repository reads **User**, **Profile** (`display_name`, optional `pronouns`, optional `background`, `updateTime`), primary email, `tayt_admin.user_onboarding_completions` status, own-row `tayt_admin.instance_admins` status, own-row `tayt_user.studio_admins` count, or paginated/single `tayt_user.studios` projections (by UUIDv4 `public_id` or **Alias**), or executes a masked **Profile** update for a specific `user_id` and subsequently returns the physical JDBC connection to the HikariCP pool
- **THEN** the runner executes `set_config('tayt.current_user_id', ..., true)` (`is_local = true`) inside the transaction boundary so user-scoped reads and `1:0..1` **Profile** upserts/deletes affect only that **User**'s allowed rows, and any subsequent transaction borrowing the same pooled connection without setting `user_id` observes an empty `tayt.current_user_id` and zero rows

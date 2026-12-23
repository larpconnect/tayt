## Context

**Tayt** currently operates an eight-module Gradle `9.9.4` and Java 25 LTS slice (`:parent`, `:bom`, `:test`, `:common`, `:api`, `:database`, `:server`, `:integration`) running Spring Boot `4.2.1` behind an HAProxy `3.4` **Front Door Proxy** against a PostgreSQL `19.0` + PostGIS `3.7` `database` container in `compose.yaml`. Today, `compose.yaml` passes a single `TAYT_DATABASE_PASSWORD` to both `database` (`POSTGRES_USER=tayt`) and `server` (`spring.datasource.*`), which leaves the runtime `:server` process connected as a PostgreSQL cluster superuser with unrestricted DDL privileges and provides no Flyway schema migration pipeline or multi-role privilege separation.

Prior in-force repository ADRs reviewed before authoring this design:
- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`): Every Gradle module applies `tayt-platform`, `tayt-library`, or `tayt-application` (inheriting `tayt-common`) with Spotless, Checkstyle (`maxWarnings = 0`), ErrorProne + NullAway (**Null-Marked** JSpecify mode), SpotBugs (`Effort.MAX`), and JaCoCo (`85%` line / `90%` branch) gates intact.
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`): All external coordinates and versions live in `gradle/libs.versions.toml` (**Version Catalog**), external BOMs/constraints in `:parent`, and internal module constraints in `:bom`.
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`): Each Spring-aware library module exposes at most one explicit public `@Configuration(proxyBeanMethods = false)` **Module Configuration** at its root package (`org.larpconnect.tayt.<module>`) without `@ComponentScan` or sibling `@Import`, assembled exclusively at `:server`'s **Module Composition Root**. Note `ADR-0003`'s revisit trigger (*"If a second executable application (such as `:migration`) needs to compose a subset of library Module Configuration classes alongside `:server`"*): because `:migration` is designed as a Spring-free pure Java 25 CLI with zero dependency on Spring or `:database`, `:server` remains the sole Spring **Module Composition Root** and `ADR-0003` stays in force without supersession.
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`): `api/src/main/resources/openapi/openapi.json` governs all public HTTP payloads (`200` `{"status": "UP"}` and `500` `{"status": "DOWN"}` with `additionalProperties: false`), enforced via Spring MVC route parity and JSON Schema 2020-12 wire validation.

### C4 Architecture Views (Strict C4 Notation)

#### Level 2 — C4 Container Diagram (`Tayt` Serving, Pre-Launch Migration, and Three-Role Database Slice)

```mermaid
flowchart TB
  client["External Client or Uptime Monitor
[External System]
Polls public service availability"]

  cucumber["Cucumber + Testcontainers Runner
[External Test System: JUnit 6 / Cucumber 8.1 / Testcontainers 2.0]
Provisions 4 Ephemeral Credentials and verifies Compose health, credential scrubbing, PostGIS, and edge rules"]

  subgraph taytSystem["Tayt [Software System]"]
    haproxy["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Single HTTP ingress on :8080; forwards public API traffic, denies /actuator/*, and maps 502/503/504 to 500 DOWN JSON"]

    serverContainer["Tayt Application Container (server)
[Container: Java 25 LTS Runtime Image]
Entrypoint runs Spring-free :migration Flyway CLI as role tayt, scrubs TAYT_DATABASE_MIGRATION_*, then execs Spring Boot 4.2.1 :server as PID 1 connected via tayt_user and tayt_admin pools"]

    database["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 / PostGIS 3.7 on Debian Trixie]
Initializes cluster as postgres superuser, provisions NOSUPERUSER roles (tayt, tayt_admin, tayt_user), and hosts schemas tayt, tayt_admin, tayt_user, and public (PostGIS)"]
  end

  client -->|"Requests health status [HTTP/1.1 GET /healthz, JSON]"| haproxy
  cucumber -->|"Verifies /healthz, outage recovery, and /actuator/* denial [HTTP/1.1, JSON]"| haproxy
  cucumber -->|"Inspects PostgreSQL 19+/PostGIS, PID 1 env scrubbing, & simulates DB outages [Docker Exec / Engine API]"| database
  cucumber -->|"Simulates drain/restart & verifies migration password scrubbed from PID 1 [Docker Exec / Engine API]"| serverContainer
  haproxy -->|"Forwards public API traffic [HTTP/1.1 :8080 GET /healthz, JSON]"| serverContainer
  haproxy -->|"Probes JVM process liveness [HTTP/1.1 :8081 GET /actuator/health/liveness]"| serverContainer
  serverContainer -->|"1. Pre-launch schema migrations as role tayt [JDBC / TCP :5432, Flyway 12.11]"| database
  serverContainer -->|"2. Runtime userland & admin queries / SELECT 1 probes as tayt_user and tayt_admin [JDBC / TCP :5432]"| database
```

#### Level 3 — C4 Component Diagram (`Tayt Application Container` Internals)

```mermaid
flowchart TB
  haproxyEdge["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]"]

  pgDatabase["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 + PostGIS 3.7]
Schemas: tayt (DDL/Flyway history), tayt_admin, tayt_user, public (PostGIS)"]

  subgraph appContainer["Tayt Application Container [Container: Java 25 LTS Runtime Image]"]
    entrypoint["Container Entrypoint (/opt/tayt/entrypoint.sh)
[Component: POSIX Shell Bootstrap]
Runs :migration, aborts on non-zero exit, unsets TAYT_DATABASE_MIGRATION_*, and execs :server as PID 1"]

    subgraph migrationProcess["Pre-Launch Migration CLI (:migration — exits before :server launches)"]
      migMain["MigrationApplication (:migration)
[Component: Java 25 CLI Entry Point]
Orchestrates fail-closed config loading and Flyway execution"]

      migConfig["MigrationConfigLoader (:migration)
[Component: IOSP-Lite Environment Reader]
Reads TAYT_DATABASE_URL and TAYT_DATABASE_MIGRATION_*; fails closed if password blank"]

      migRunner["FlywayMigrationExecutor (:migration)
[Component: IOSP-Lite Flyway Runner]
Executes classpath:db/migration (V1 three-schema baseline) into tayt.flyway_schema_history"]
    end

    subgraph serverProcess["Runtime Server Process (:server — PID 1 after exec)"]
      compRoot["ServerApplication (:server)
[Component: Spring Boot @SpringBootApplication(proxyBeanMethods = false)]
Sole Spring Module Composition Root; imports ApiModuleConfiguration and DatabaseModuleConfiguration"]

      apiConfig["ApiModuleConfiguration (:api)
[Component: Spring @Configuration(proxyBeanMethods = false)]
Registers HealthzController and DefaultHealthStatusEvaluator"]

      dbConfig["DatabaseModuleConfiguration (:database)
[Component: Spring @Configuration(proxyBeanMethods = false)]
Registers @Primary tayt_user and @AdminDatabase tayt_admin lazy Hikari pools, JdbcClients, and dual-pool probe"]

      userPool["Userland Pool & JdbcClient (:database)
[Component: @Primary LazyConnectionDataSourceProxy + HikariDataSource]
Connects as tayt_user (Studio and Individual userland)"]

      adminPool["Administration Pool & JdbcClient (:database)
[Component: @AdminDatabase LazyConnectionDataSourceProxy + HikariDataSource]
Connects as tayt_admin (server administration)"]

      dualProbe["CompositeDatabaseProbe & DatabaseHealthIndicator (:database)
[Component: IOSP-Lite Dual-Pool JDBC Probe + HealthIndicator]
Executes SELECT 1 against both userland and admin JdbcClients; UP iff both return 1"]

      healthEndpoints["HealthzController (:api:8080) & Actuator Probes (:server:8081)
[Component: HTTP & Management Endpoints]
Exposes public /healthz and :8081 readiness (readinessState, drainFile, database) isolated from :8081 liveness"]
    end
  end

  entrypoint -->|"1. Invokes blocking CLI"| migMain
  migMain -->|"Loads"| migConfig
  migMain -->|"Executes"| migRunner
  migRunner -->|"Applies V1 DDL as role tayt [JDBC :5432]"| pgDatabase
  entrypoint -->|"2. Unsets migration env & execs PID 1"| compRoot
  compRoot -->|"Imports"| apiConfig
  compRoot -->|"Imports"| dbConfig
  dbConfig -->|"Wires"| userPool
  dbConfig -->|"Wires"| adminPool
  dbConfig -->|"Wires"| dualProbe
  dualProbe -->|"SELECT 1"| userPool
  dualProbe -->|"SELECT 1"| adminPool
  userPool -->|"Connects as tayt_user [JDBC :5432]"| pgDatabase
  adminPool -->|"Connects as tayt_admin [JDBC :5432]"| pgDatabase
  haproxyEdge -->|"GET /healthz [:8080] & liveness [:8081]"| healthEndpoints
  healthEndpoints -->|"Evaluates readiness"| dualProbe
```

**Diagram Boundaries, Responsibilities, Assumptions, and Open Questions:**
- **Single application container, two sequential JVM lifecycles**: `compose.yaml` keeps its three-container topology (`haproxy`, `server`, `database`). Inside `server`, `/opt/tayt/entrypoint.sh` executes `:migration` synchronously, unsets all `TAYT_DATABASE_MIGRATION_*` variables (`TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_MIGRATION_USERNAME`, `TAYT_DATABASE_MIGRATION_CONNECT_RETRIES`, and `TAYT_DATABASE_MIGRATION_CONNECT_RETRY_INTERVAL_SECONDS`), and `exec`s `:server` as PID 1 so the long-lived Spring Boot JVM never runs with `tayt` DDL credentials or migration settings in its process environment.
- **Spring-free `:migration` boundary**: `:migration` (`org.larpconnect.tayt.migration`) invokes Flyway directly on Java 25 with zero dependency on Spring, `:api`, `:database`, or `:server`, avoiding a second Spring Boot context startup penalty on every container launch.
- **Credential tier isolation**: `TAYT_DATABASE_SUPERUSER_PASSWORD` is bound exclusively to the `database` service (`POSTGRES_USER=postgres`) and never passed to `server`; `server` receives `TAYT_DATABASE_MIGRATION_PASSWORD` (for pre-launch `:migration` only), `TAYT_DATABASE_ADMIN_PASSWORD`, and `TAYT_DATABASE_USER_PASSWORD`.
- **Declarative schema boundary**: Per project scope, `V1__initialize_schemas_and_privileges.sql` establishes only the declarative three-schema layout and default privileges with zero dummy or test tables, and `:integration` does not couple tests to declarative schema/ACL catalog queries.
- **Open questions**: None unresolved; the two new durable architectural commitments (pre-launch Spring-free `:migration` CLI and three-tier PostgreSQL role/schema separation) are captured as repository-level ADRs in the `adr` phase.

## Goals / Non-Goals

**Goals:**
- Expand the Gradle build from eight to nine modules by adding `:migration` (`org.larpconnect.tayt.migration`) applying `tayt-application` (`ADR-0001`, `ADR-0002`), using Spring Boot `4.2.1` BOM-managed Flyway (`12.11.0`), HikariCP, PostgreSQL JDBC, and Logback coordinates.
- Provision three non-superuser PostgreSQL `LOGIN` roles (`tayt`, `tayt_admin`, `tayt_user`) via `docker/database/initdb/` using four distinct fail-closed runtime password variables (`TAYT_DATABASE_SUPERUSER_PASSWORD`, `TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, `TAYT_DATABASE_USER_PASSWORD`).
- Author `V1__initialize_schemas_and_privileges.sql` in `:migration` so role `tayt` creates and owns schemas `tayt`, `tayt_admin`, and `tayt_user` (zero runtime DDL privileges), locks down `public` `CREATE`, grants default DML on `tayt_admin` and `tayt_user` to `tayt_admin` and on `tayt_user` to `tayt_user`, and grants `USAGE`-only visibility for `tayt_admin` -> `tayt` and `tayt_user` -> `{tayt, tayt_admin}` for future per-table `SELECT` grants.
- Package both `:migration` and `:server` into `docker/server/Dockerfile` with an entrypoint that runs `:migration` first, fails fast on migration errors, scrubs `TAYT_DATABASE_MIGRATION_*` variables, and `exec`s `:server` as PID 1.
- Configure two lazy, non-fatal Hikari `DataSource` pools and `JdbcClient` beans (`@Primary` `tayt_user` and `@AdminDatabase` `tayt_admin`) in `DatabaseModuleConfiguration` (`:database`) and probe both pools with `SELECT 1` for `/healthz` and `:8081` **Readiness Probe** evaluation while keeping `:8081` **Liveness Probe** independent of PostgreSQL outages.
- Update `:integration` ArchUnit rules for the nine-module DAG and Cucumber `ComposeContainer` tests for four-credential **Ephemeral Credential** generation, fail-closed Compose checks, and PID 1 migration-password scrubbing.

**Non-Goals:**
- Creating application tables or dummy test tables (`SELECT 1` remains the sole runtime query).
- Writing integration tests that assert declarative schema existence or PostgreSQL ACL permission tables.
- Introducing Hibernate ORM / JPA or Row-Level Security transaction runners before domain tables exist.
- Modifying `api/src/main/resources/openapi/openapi.json` (`GET /healthz` contract is unchanged).

## Decisions

### 1. Nine-Module DAG with Spring-Free `:migration` CLI and BOM-Managed Flyway 12.11.0
- **Choice**: Activate `:migration` (`org.larpconnect.tayt.migration`) in `settings.gradle.kts` and `bom/build.gradle.kts` applying `tayt-application` (`mainClass = "org.larpconnect.tayt.migration.MigrationApplication"`), and add BOM-managed coordinates to `gradle/libs.versions.toml` (versions resolved via `spring-boot-dependencies:4.2.1` in `:parent`):

| Artifact | Managed Version (`spring-boot-dependencies` `4.2.1`) | Module & Scope |
| --- | --- | --- |
| `org.flywaydb:flyway-core` | `12.11.0` | `:migration` (`implementation`) |
| `org.flywaydb:flyway-database-postgresql` | `12.11.0` | `:migration` (`runtimeOnly`) |
| `ch.qos.logback:logback-classic` | `1.6.8` | `:migration` (`runtimeOnly`) |
| `com.zaxxer:HikariCP` | `7.1.0` | `:database` (`implementation`) |
| `org.postgresql:postgresql` | `42.7.15` | `:database`, `:migration`, `:server` (`runtimeOnly`) |

  - `:migration` depends only on `:parent`, `:common`, `flyway-core`, `flyway-database-postgresql`, `jspecify`, `runtimeOnly(postgresql)`, and `runtimeOnly(logback-classic)`, with **IOSP-Lite** and **Pure Factory Isolation** separation between `MigrationApplication` (CLI orchestrator), `MigrationConfigLoader` (fail-closed env reader for `TAYT_DATABASE_URL`, `TAYT_DATABASE_MIGRATION_USERNAME`, `TAYT_DATABASE_MIGRATION_PASSWORD`, and bounded `connectRetries`), and `FlywayMigrationExecutor` (wrapping Flyway API calls).
  - SQL migration scripts live inside `migration/src/main/resources/db/migration/` so neither `:database` nor `:server` carries DDL scripts or Flyway JARs on its runtime classpath.
- **Rationale**: Running `:migration` right before `:server` inside the same container entrypoint makes startup latency directly additive. A Spring-free Java 25 CLI executes Flyway in minimal time without booting a second Spring `ApplicationContext`, keeps `:server` as the sole Spring **Module Composition Root** under `ADR-0003`, and keeps DDL tooling completely absent from `:server`.
- **Alternatives considered**:
  - *Spring Boot CLI in `:migration` (`spring-boot-starter-flyway`)*: Doubles Spring context bootstrap work during container startup and requires revisiting `ADR-0003` for zero functional gain in a one-shot CLI.
  - *Running Flyway inside `:server` on Spring startup*: Forces the long-lived `:server` process to hold `tayt` DDL credentials permanently, violating least-privilege role separation.

### 2. Cluster Role Provisioning in `docker/database/initdb/` vs. Declarative Schemas in Flyway `V1`
- **Choice**:
  - Configure `database` in `compose.yaml` with `POSTGRES_USER: postgres`, `POSTGRES_DB: ${TAYT_DATABASE_NAME:-tayt}`, and `POSTGRES_PASSWORD: ${TAYT_DATABASE_SUPERUSER_PASSWORD:?...}`, plus `TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, and `TAYT_DATABASE_USER_PASSWORD` (keeping `pg_isready -h 127.0.0.1 -p 5432 -U "$$POSTGRES_USER" -d "$$POSTGRES_DB"`).
  - Add `docker/database/initdb/05-roles.sh` (`0755`, executing alphabetically before `10-postgis.sql`) using `psql -v ON_ERROR_STOP=1 --set=db_name="$POSTGRES_DB"` with `psql` `\getenv` inside the heredoc (keeping passwords out of `argv`) and `:'var'` literal escaping (preventing SQL injection on arbitrary characters in random passwords) to:
    1. Create `tayt`, `tayt_admin`, and `tayt_user` with `LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS` and their respective passwords.
    2. Set role-level search paths (`ALTER ROLE tayt SET search_path = tayt, public;`, `ALTER ROLE tayt_admin SET search_path = tayt_admin, public;`, `ALTER ROLE tayt_user SET search_path = tayt_user, public;`) while running as superuser `postgres`—avoiding `ALTER ROLE` permission errors when `tayt` (without `CREATEROLE`/`ADMIN`) later runs Flyway.
    3. Transfer ownership of database `tayt` to role `tayt`, `REVOKE ALL ON DATABASE tayt FROM PUBLIC`, and `GRANT CONNECT ON DATABASE tayt TO tayt, tayt_admin, tayt_user`.
  - Keep `docker/database/initdb/10-postgis.sql` (`CREATE EXTENSION IF NOT EXISTS postgis;`) running as superuser `postgres` so PostGIS types/functions install cleanly into `public`.
- **Rationale**: In PostgreSQL, `LOGIN` roles and passwords carry secret material and cluster-global scope (provisioned by infrastructure/DBA in production and `initdb` in Compose), whereas schemas and table/default privileges are database-local declarative DDL ideal for versioned Flyway migrations executed by a non-superuser database owner (`tayt`) without `CREATEROLE`.
- **Alternatives considered**:
  - *Keeping `POSTGRES_USER=tayt`*: Official `postgres:19` images unconditionally make `POSTGRES_USER` a cluster `SUPERUSER`, defeating DDL/superuser separation and bypassing future Row-Level Security policies unless carefully downgraded.
  - *Creating `tayt_admin` and `tayt_user` inside Flyway via password placeholders*: Requires granting `CREATEROLE` to `tayt` and passing runtime `tayt_admin`/`tayt_user` passwords into `:migration` on every run.

### 3. Three-Schema Ownership and Cross-Schema Privilege Matrix in `V1__initialize_schemas_and_privileges.sql`
- **Choice**: Configure Flyway with `defaultSchema("tayt")`, `schemas("tayt")`, and `createSchemas(true)` (placing `tayt.flyway_schema_history` inside `tayt`), and author `V1__initialize_schemas_and_privileges.sql` (executed as `tayt`) to enforce:

| Target Schema | Schema Owner (`CREATE` / DDL) | `tayt_admin` Privileges | `tayt_user` Privileges | `PUBLIC` Privileges |
| --- | --- | --- | --- | --- |
| `tayt` | `tayt` | `USAGE` only (no default table grants; per-table `SELECT` opt-in; `flyway_schema_history` hidden) | `USAGE` only (no default table grants; per-table `SELECT` opt-in) | None (`REVOKE ALL`) |
| `tayt_admin` | `tayt` | `USAGE` + default DML (`SELECT, INSERT, UPDATE, DELETE` on tables; `USAGE, SELECT, UPDATE` on sequences; `EXECUTE` on functions) | `USAGE` only (no default table grants; per-table `SELECT` opt-in) | None (`REVOKE ALL`) |
| `tayt_user` | `tayt` | `USAGE` + default DML (`SELECT, INSERT, UPDATE, DELETE` on tables; `USAGE, SELECT, UPDATE` on sequences; `EXECUTE` on functions) | `USAGE` + default DML (`SELECT, INSERT, UPDATE, DELETE` on tables; `USAGE, SELECT, UPDATE` on sequences; `EXECUTE` on functions) | None (`REVOKE ALL`) |
| `public` | `pg_database_owner` (`tayt`) | `USAGE` (via `PUBLIC`, for PostGIS functions/types; zero `CREATE`) | `USAGE` (via `PUBLIC`, for PostGIS functions/types; zero `CREATE`) | `USAGE` only (`REVOKE CREATE`) |

- **Rationale**: Making `tayt` the owner of all three schemas guarantees that neither `tayt_admin` nor `tayt_user` can execute `CREATE`, `ALTER`, or `DROP` DDL in any schema, even under SQL injection. Revoking global default `EXECUTE` on functions from `PUBLIC` for role `tayt` and granting `USAGE` without default `SELECT` on cross-tier schemas (`tayt_admin` -> `tayt`, and `tayt_user` -> `{tayt, tayt_admin}`) enables explicit `GRANT SELECT ON <schema>.<table> TO <role>` in future table migrations while keeping unshared tables and functions (including `tayt.flyway_schema_history`) inaccessible by default, whereas `tayt_admin` receives default DML across both `tayt_admin` and `tayt_user` for administrative operations.
- **Alternatives considered**:
  - *Assigning `AUTHORIZATION tayt_admin` / `AUTHORIZATION tayt_user` on their respective schemas*: PostgreSQL schema owners inherently possess `CREATE` and `DROP` DDL rights on their owned schema and would require granting role membership back to `tayt` for migrations.

### 4. Pre-Launch Container Entrypoint with DDL Credential Scrubbing
- **Choice**:
  - Update `docker/server/Dockerfile` to copy `migration/build.gradle.kts` in the cached dependency layer and `migration/src/main` in the compile layer, run `./gradlew --no-daemon :migration:installDist :server:installDist -x check`, copy distributions to `/opt/tayt/migration` and `/opt/tayt/server`, and set `ENTRYPOINT ["/opt/tayt/entrypoint.sh"]`.
  - Write `docker/server/entrypoint.sh` (`#!/usr/bin/env sh`, `set -eu`):
    1. Run `/opt/tayt/migration/bin/migration` (with bounded Flyway connection retries, e.g. `15` retries at `1s` intervals, to absorb brief startup races outside Compose).
    2. Run `unset TAYT_DATABASE_MIGRATION_PASSWORD TAYT_DATABASE_MIGRATION_USERNAME TAYT_DATABASE_MIGRATION_CONNECT_RETRIES TAYT_DATABASE_MIGRATION_CONNECT_RETRY_INTERVAL_SECONDS` (scrubbing all `TAYT_DATABASE_MIGRATION_*` variables).
    3. Run `exec /opt/tayt/server/bin/server "$@"`.
- **Rationale**: Satisfies running `:migration` automatically before `:server` inside the container, fails closed before `:server` binds `:8080`/`:8081` if any migration fails, preserves PID 1 signal delivery (`SIGTERM`) to `:server` via `exec`, and scrubs DDL credentials from `/proc/1/environ` and `System.getenv()` inside `:server`.
- **Alternatives considered**:
  - *Launching `:server` as a child process of the shell script without `exec`*: Breaks direct signal forwarding to the JVM and keeps the parent shell resident.

### 5. Dual Lazy `DataSource` Pools (`@Primary` `tayt_user` + `@AdminDatabase` `tayt_admin`) and Dual `SELECT 1` Probe
- **Choice**:
  - In `org.larpconnect.tayt.database`:
    - Introduce `@Qualifier` annotation `@AdminDatabase` (`@Target({FIELD, PARAMETER, METHOD})`, `@Retention(RUNTIME)`).
    - Configure immutable pool settings (`DatabaseConnectionSettings` / property bindings `tayt.database.url`, `tayt.database.user.{username,password,max-pool-size}`, `tayt.database.admin.{username,password,max-pool-size}`, `tayt.database.hikari.{initialization-fail-timeout,connection-timeout-ms,validation-timeout-ms}`, `tayt.database.query-timeout-seconds`) in `DatabaseModuleConfiguration` (`@Configuration(proxyBeanMethods = false)`):
      - `@Bean @Primary DataSource userDataSource(...)` returning a `ManagedLazyDataSource` (`LazyConnectionDataSourceProxy` implementing `DisposableBean` to close its encapsulated `HikariDataSource` on shutdown, hiding raw `HikariDataSource` beans from the Spring context; `username` default `tayt_user`, `max-pool-size` default `10`, `initializationFailTimeout = -1`, `connectionTimeout = 2000`, `validationTimeout = 1000`).
      - `@Bean @AdminDatabase DataSource adminDataSource(...)` returning a `ManagedLazyDataSource` (`username` default `tayt_admin`, `max-pool-size` default `5`, same lazy/non-fatal timeouts).
      - `@Bean @Primary JdbcClient userJdbcClient(DataSource userDataSource, ...)` and `@Bean @AdminDatabase JdbcClient adminJdbcClient(@AdminDatabase DataSource adminDataSource, ...)` backed by `JdbcTemplate` instances with `queryTimeout = 2` seconds.
    - Update `DatabaseModuleConfiguration` health wiring: instantiate two `DefaultDatabaseProbe` instances (one per `JdbcClient`) composed by `CompositeDatabaseProbe` (`DatabaseProbe`), which short-circuits on a failed primary (`tayt_user`) probe and returns `true` only when `SELECT 1` returns `1` on **both** `tayt_user` and `tayt_admin` pools. `DatabaseHealthIndicator` (`database`) remains the single readiness health contributor (`management.endpoint.health.group.readiness.include=readinessState,drainFile,database`).
  - Update `server/src/main/resources/application.properties` to bind `tayt.database.url=${TAYT_DATABASE_URL:jdbc:postgresql://localhost:5432/tayt}`, `tayt.database.user.username=${TAYT_DATABASE_USER_USERNAME:tayt_user}`, `tayt.database.user.password=${TAYT_DATABASE_USER_PASSWORD:}`, `tayt.database.admin.username=${TAYT_DATABASE_ADMIN_USERNAME:tayt_admin}`, and `tayt.database.admin.password=${TAYT_DATABASE_ADMIN_PASSWORD:}`.
- **Rationale**:
  - Defining explicit `@Primary` and `@AdminDatabase` `DataSource` and `JdbcClient` beans causes Spring Boot's single-datasource `DataSourceAutoConfiguration` to back off deterministically without auto-configuration exclusions or proxy magic (`tayt-spring`, `ADR-0003`).
  - Wrapping both pools in `LazyConnectionDataSourceProxy` with `initializationFailTimeout = -1` preserves `:server`'s ability to start cleanly when PostgreSQL is unavailable while reporting `500` `{"status": "DOWN"}` on `GET /healthz` until both pools can execute `SELECT 1`.
- **Alternatives considered**:
  - *Exposing two separate Actuator health indicators (`userDatabase` and `adminDatabase`)*: Requires updating readiness group configuration and adds surface area when `GET /healthz` already collapses readiness to binary `UP` / `DOWN`.

### 6. Layer 1 Unit Tests and `:integration` Nine-Module Verification
- **Choice**:
  - `:migration` unit tests (`MigrationConfigLoaderTest`, `FlywayMigrationExecutorTest`, `MigrationApplicationTest`) use JUnit 6, AssertJ, and Mockito (`>= 85%` line / `>= 90%` branch JaCoCo coverage, zero Testcontainers) covering missing/blank password fail-closed exit, valid migration invocation, and Flyway failure propagation.
  - `:database` and `:server` unit tests verify dual-pool configuration, `CompositeDatabaseProbe` truth table (`user UP + admin UP -> UP`; `user DOWN`, `admin DOWN`, or both `DOWN -> DOWN`), and `ServerApplicationTest` (`@MockitoBean` for `@Primary JdbcClient` and `@AdminDatabase JdbcClient`) across `200 UP` and `500 DOWN` states.
  - `:integration`:
    - Update `ArchitectureClasspath` (`MODULE_SOURCE_PATTERN` adding `migration`) and `ArchitectureIntegrationTest` (`NON_LIBRARY_MODULES` adding `migration`; `forbidModuleDeps("migration", "api", "database", "server", "test", "integration")`; `noClasses().that().resideInAPackage("..migration..").should().dependOnClassesThat().resideInAPackage("org.springframework..")`; `:migration` added to `auditedSiblingModules`).
    - Update `ServingStackFixture`, `ComposeDatabaseSupport`, and `database.feature` / `DatabaseStepDefinitions` to generate four `SecureRandom` **Ephemeral Credential** passwords, verify fail-closed `docker compose config` when any of the four required password variables is unset or empty, verify `:server`'s PID 1 environment (`/proc/1/environ`) does not contain `TAYT_DATABASE_MIGRATION_PASSWORD`, and verify `SELECT PostGIS_Version()` and `/healthz` outage/recovery without creating test tables or querying declarative schema ACLs.
- **Rationale**: Honors the explicit constraint against test tables and declarative schema-permission tests while thoroughly testing operational failure modes, credential hygiene, and module boundaries.
- **Alternatives considered**:
  - *Querying `information_schema` / `has_schema_privilege` in Cucumber*: Explicitly ruled out as brittle duplication of declarative SQL migrations.

## Risks / Trade-offs

- **[Shell password interpolation into `initdb` SQL could break or inject SQL if a random password contains `'` or `\`]** -> Load passwords inside `05-roles.sh`'s `psql` heredoc via `\getenv` (keeping secrets out of `psql` CLI `argv`) and reference them with `psql`'s `:'var'` literal quoting, never via shell string expansion inside SQL single quotes.
- **[Container `docker inspect` metadata still shows container-level env vars passed via `compose.yaml` even after `unset` in `entrypoint.sh`]** -> Document clearly that `unset` scrubs `TAYT_DATABASE_MIGRATION_PASSWORD` from the running `:server` JVM process (`/proc/1/environ` and `System.getenv()`) to prevent in-process credential leakage, while `TAYT_DATABASE_SUPERUSER_PASSWORD` is never passed to the `server` container at all; future HA production deployments can run `:migration` as an isolated pre-deploy job using the exact same `/opt/tayt/migration/bin/migration` binary.
- **[Dual-pool `SELECT 1` timeouts during a full database outage must stay well below HAProxy's `10s` `timeout server`]** -> `CompositeDatabaseProbe` short-circuits when the primary (`tayt_user`) probe fails rather than unconditionally probing the secondary (`tayt_admin`) pool, avoiding doubled outage latency (`2 * (connectionTimeout + queryTimeout) ~= 8s`). With `connection-timeout-ms = 2000` and `query-timeout-seconds = 2`, worst-case full-outage probe latency stays bounded to a single pool (`<= 4s`), remaining comfortably below HAProxy's `10s` server timeout so `:server` still returns its OpenAPI-valid `500` `{"status": "DOWN"}` JSON directly.
- **[Existing local Docker volume (`tayt-database-data`) initialized prior to `05-roles.sh` will not re-run `/docker-entrypoint-initdb.d/`]** -> Note in `Migration Plan` and `README.md` that developers upgrading an existing local volume must reset it once with `docker compose down -v`.

## Migration Plan

1. Update `gradle/libs.versions.toml`, `settings.gradle.kts`, `parent/build.gradle.kts`, and `bom/build.gradle.kts` to register `:migration` and BOM-managed Flyway, HikariCP, and Logback coordinates.
2. Implement `:migration` (`MigrationApplication`, `MigrationConfigLoader`, `FlywayMigrationExecutor`, `V1__initialize_schemas_and_privileges.sql`, and Layer 1 unit tests) in parallel with `:database` dual-pool wiring (`@AdminDatabase`, `DatabaseModuleConfiguration`, `CompositeDatabaseProbe`, unit tests), container/Compose updates (`docker/database/initdb/05-roles.sh`, `docker/server/entrypoint.sh`, `Dockerfile`s, `compose.yaml`), and `README.md`.
3. Update `:server` (`application.properties` and `ServerApplicationTest`) for the dual-pool `:database` configuration and verify `./gradlew :migration:check :database:check :server:check :migration:installDist :server:installDist`.
4. Update `:integration` (`build.gradle.kts`, nine-module ArchUnit checks, four-password `ServingStackFixture` / `ComposeDatabaseSupport`, and Cucumber scenarios) and run `./gradlew check build`.
5. For existing local Compose environments, run `docker compose down -v` once before `docker compose up --build` so PostgreSQL executes `05-roles.sh` on a fresh volume. Rollback before domain tables land is a Git revert paired with `docker compose down -v --rmi local`.

## Open Questions

None. All four in-force repository ADRs (`ADR-0001` through `ADR-0004`) remain valid without supersession. Two new durable architectural commitments introduced by this design qualify for repository-level ADRs in the `adr` step:
1. **`ADR-0005`**: Execute Flyway schema migrations via a standalone Spring-free `:migration` Java 25 CLI prior to launching `:server` (scrubbing DDL credentials before `exec`-ing `:server`).
2. **`ADR-0006`**: Enforce three-tier PostgreSQL non-superuser role and schema privilege separation (`tayt` DDL/schema owner, `tayt_admin` administration pool, and `tayt_user` userland pool).

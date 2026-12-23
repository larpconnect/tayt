# Tayt

[![CI](https://github.com/larpconnect/tayt/actions/workflows/ci.yml/badge.svg)](https://github.com/larpconnect/tayt/actions/workflows/ci.yml)

**Tayt**, also called **Skein**, is a multi-module Java 25 LTS and Gradle project built around centralized dependency governance, strict static analysis, and automated verification gates.

## Prerequisites

- **Java 25 LTS**: Installed locally or auto-provisioned via Gradle's Foojay toolchain resolver, invoked through the pinned Gradle wrapper (`./gradlew`, Gradle `9.9.4`).
- **Docker and Docker Compose**: Required to run the local **Front Door Proxy** (`haproxy`), `server` (running pre-launch `:migration` before `:server`), and PostgreSQL 19 + PostGIS `database` serving stack (`docker compose up --build`) and to execute `:integration` Testcontainers `ComposeContainer` acceptance tests during `./gradlew check` and `./gradlew check build`.

## Build Architecture

### Nine-Module Layout

Shared **Convention Plugins** (`tayt-common`, `tayt-platform`, `tayt-library`, `tayt-application`) live in the `build-logic` included build and consume dependency versions from the centralized `gradle/libs.versions.toml` **Version Catalog**.

Each Java module enforces **Package-to-Module Parity** under `org.larpconnect.tayt.<module>` and JSpecify **Null-Marked** defaults via `package-info.java`:

| Module | Convention Plugin | Top-Level Package | Role |
| --- | --- | --- | --- |
| `:parent` | `tayt-platform` | *(none — Java Platform)* | Imports external BOMs (`junit-bom`, `spring-boot-dependencies`, `cucumber-bom`, `testcontainers-bom`) and constrains external dependencies (`assertj-core`, `slf4j-api`, `guava`, `jspecify`, `json-schema-validator`, `archunit-junit6`) with no bytecode. |
| `:bom` | `tayt-platform` | *(none — Java Platform)* | Imports `:parent` and constrains internal modules (`:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:integration`) with no bytecode. |
| `:test` | `tayt-library` | `org.larpconnect.tayt.test` | Shared unit-test support library exposing JUnit 6, AssertJ, Mockito, and JSpecify APIs (excluding Testcontainers). |
| `:common` | `tayt-library` | `org.larpconnect.tayt.common` | Shared core library exposing SLF4J, Guava, and JSpecify APIs. |
| `:api` | `tayt-library` | `org.larpconnect.tayt.api` | Canonical OpenAPI `3.1` contract (`openapi.json`), Java 25 `record` DTOs, `GET /healthz` controller and evaluator, explicit `ApiModuleConfiguration` **Module Configuration**, and dual OpenAPI drift guards. |
| `:database` | `tayt-library` | `org.larpconnect.tayt.database` | Explicit `DatabaseModuleConfiguration` **Module Configuration**, dual lazy runtime Hikari `DataSource` pools and `JdbcClient` beans (`@Primary` `tayt_user` and `@AdminDatabase` `tayt_admin`), dual-pool `SELECT 1` JDBC health probe and indicator, and focused Spring JDBC / HikariCP / PostgreSQL driver dependencies. |
| `:migration` | `tayt-application` | `org.larpconnect.tayt.migration` | Standalone Spring-free Java 25 Flyway CLI (`MigrationApplication`) running versioned SQL migrations (`classpath:db/migration`) as non-superuser owner role `tayt` (`tayt.flyway_schema_history`) prior to launching `:server`. |
| `:server` | `tayt-application` | `org.larpconnect.tayt.server` | Spring Boot `4.2.1` **Module Composition Root** (`ServerApplication`) on Java 25 virtual threads, composing `:api` and `:database` across the nine-module layout with dual-pool runtime connections (`tayt_user` userland and `tayt_admin` administration), serving public API routes on `:8080`, and isolating Actuator **Liveness Probe** and **Readiness Probe** endpoints on **Internal Management Port** `:8081`. |
| `:integration` | `tayt-library` | `org.larpconnect.tayt.integration` | Exclusive home of ArchUnit structural boundary tests and Cucumber + Testcontainers `ComposeContainer` end-to-end acceptance suites (zero production classes beyond `package-info.java`). |

### Automated Verification Gates

Running `./gradlew check` enforces:

- **Spotless**: Google Java Format (100-character line wrapping) for `.java` files and consistent formatting for `*.gradle.kts` scripts.
- **Checkstyle**: Google Java Style rules plus repository metric limits (`100` char lines, `500` file SLOC, `50` method SLOC, `10` cyclomatic complexity, `200` NPath complexity) with zero warnings allowed (`maxWarnings = 0`).
- **ErrorProne + NullAway**: Compile-time static bug detection and JSpecify **Null-Marked** enforcement across both main and test sources under `org.larpconnect.tayt`.
- **SpotBugs**: Bytecode static analysis at `Effort.MAX` with XML and HTML reports.
- **JUnit 6 + JaCoCo**: Unit tests on JUnit Platform with XML/HTML coverage reports and minimum thresholds of **85% line coverage** and **90% branch coverage**.
- **OpenAPI Drift Guards (`:api` & `:integration`)**: Spring MVC route-parity verification and JSON Schema 2020-12 wire validation against `openapi.json`.
- **ArchUnit & Cucumber Compose Acceptance (`:integration`)**: Nine-module structural boundary enforcement (**Package-to-Module Parity**, acyclic dependencies, Spring-free `:migration` isolation, explicit **Module Configuration**, Testcontainers containment) and end-to-end Docker Compose healthcheck and database verification via Testcontainers `ComposeContainer`.

## Common Commands

Verify the pinned Gradle wrapper version:

```bash
./gradlew --version
```

Run all formatting, static analysis, unit test, coverage, and `:integration` verification checks:

```bash
./gradlew check
```

Build and verify all modules (equivalent to CI):

```bash
./gradlew check build
```

Auto-format Java sources and Kotlin Gradle build scripts:

```bash
./gradlew spotlessApply
```

Build the `:migration` CLI distribution:

```bash
./gradlew :migration:installDist
```

Run the standalone `:migration` Flyway CLI locally (reads `TAYT_DATABASE_URL`, `TAYT_DATABASE_MIGRATION_USERNAME` defaulting to `tayt`, and required non-blank `TAYT_DATABASE_MIGRATION_PASSWORD`):

```bash
./gradlew :migration:run
```

Build the `:server` application distribution:

```bash
./gradlew :server:installDist
```

Run the Spring Boot `:server` locally (public API on `:8080`, Actuator **Liveness Probe** and **Readiness Probe** endpoints on **Internal Management Port** `:8081`):

```bash
./gradlew :server:run
```

### Local Serving Stack

Generate and export four distinct **Ephemeral Credential** passwords (all four are required — `compose.yaml` fails closed if any variable is unset or empty, with no committed fallback passwords), then build and start the HAProxy **Front Door Proxy** (`:8080`), `server`, and PostgreSQL 19 + PostGIS `database` on the isolated internal bridge network (keeping `server:8080`, `server:8081`, and `database:5432` private):

- `TAYT_DATABASE_SUPERUSER_PASSWORD`: Cluster superuser (`postgres`) password, passed exclusively to `database` and never exposed to `server`.
- `TAYT_DATABASE_MIGRATION_PASSWORD`: Non-superuser `tayt` database-owner password used by pre-launch `:migration` to run Flyway SQL migrations.
- `TAYT_DATABASE_ADMIN_PASSWORD`: Non-superuser `tayt_admin` password used by `:server`'s secondary administration `DataSource` pool.
- `TAYT_DATABASE_USER_PASSWORD`: Non-superuser `tayt_user` password used by `:server`'s primary userland `DataSource` pool.

On startup, the `server` container entrypoint executes `:migration` to completion as role `tayt` before `:server` starts (aborting container startup on migration failure), scrubs all `TAYT_DATABASE_MIGRATION_*` variables (`TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_MIGRATION_USERNAME`, `TAYT_DATABASE_MIGRATION_CONNECT_RETRIES`, and `TAYT_DATABASE_MIGRATION_CONNECT_RETRY_INTERVAL_SECONDS`), and `exec`s `:server` as PID 1 connected solely through the `tayt_user` and `tayt_admin` runtime pools.

> If you have a pre-existing local PostgreSQL volume initialized before the three-role bootstrap was added, reset it once with `docker compose down -v` before starting the stack so PostgreSQL runs `/docker-entrypoint-initdb.d/` on a fresh volume.

```bash
export TAYT_DATABASE_SUPERUSER_PASSWORD="$(openssl rand -base64 32)"
export TAYT_DATABASE_MIGRATION_PASSWORD="$(openssl rand -base64 32)"
export TAYT_DATABASE_ADMIN_PASSWORD="$(openssl rand -base64 32)"
export TAYT_DATABASE_USER_PASSWORD="$(openssl rand -base64 32)"
docker compose up --build
```

Verify `GET /healthz` (which evaluates dual-pool database connectivity via `SELECT 1` on both `tayt_user` and `tayt_admin` pools alongside application readiness) through the **Front Door Proxy**:

```bash
curl -i http://localhost:8080/healthz
```

Expected responses through HAProxy:

- Healthy: HTTP `200` with `Content-Type: application/json` and body `{"status":"UP"}`.
- Degraded, database unreachable, or backend unavailable: HTTP `500` with `Content-Type: application/json` and body `{"status":"DOWN"}`.
- Internal Actuator paths (`/actuator` and `/actuator/*`): denied at the edge with HTTP `403`.

Stop and remove the local serving stack:

```bash
docker compose down
```

## Further Reading

- [System Design](DESIGN.md)
- [Technical Glossary](glossary/technical.md)
- [ADR-0001: Centralize Build and Quality Gates in Convention Plugins](adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md)
- [ADR-0002: Centralize Versions in Catalog and Platforms](adr/0002-centralize-versions-in-catalog-and-platforms.md)
- [ADR-0003: Explicit Spring Module Configuration](adr/0003-explicit-spring-module-configuration.md)
- [ADR-0004: Spec-First OpenAPI with Dual Drift Guards](adr/0004-spec-first-openapi-with-dual-drift-guards.md)

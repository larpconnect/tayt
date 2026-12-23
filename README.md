# Tayt

[![CI](https://github.com/larpconnect/tayt/actions/workflows/ci.yml/badge.svg)](https://github.com/larpconnect/tayt/actions/workflows/ci.yml)

**Tayt**, also called **Skein**, is a multi-module Java 25 LTS and Gradle project built around centralized dependency governance, strict static analysis, and automated verification gates.

## Prerequisites

- **Java 25 LTS**: Installed locally or auto-provisioned via Gradle's Foojay toolchain resolver, invoked through the pinned Gradle wrapper (`./gradlew`, Gradle `9.9.4`).
- **Docker and Docker Compose**: Required to run the local **Front Door Proxy** (`haproxy`), `:server`, and PostgreSQL 19 + PostGIS `database` serving stack (`docker compose up --build`) and to execute `:integration` Testcontainers `ComposeContainer` acceptance tests during `./gradlew check` and `./gradlew check build`.

## Build Architecture

### Eight-Module Layout

Shared **Convention Plugins** (`tayt-common`, `tayt-platform`, `tayt-library`, `tayt-application`) live in the `build-logic` included build and consume dependency versions from the centralized `gradle/libs.versions.toml` **Version Catalog**.

Each Java module enforces **Package-to-Module Parity** under `org.larpconnect.tayt.<module>` and JSpecify **Null-Marked** defaults via `package-info.java`:

| Module | Convention Plugin | Top-Level Package | Role |
| --- | --- | --- | --- |
| `:parent` | `tayt-platform` | *(none — Java Platform)* | Imports external BOMs (`junit-bom`, `spring-boot-dependencies`, `cucumber-bom`, `testcontainers-bom`) and constrains external dependencies (`assertj-core`, `slf4j-api`, `guava`, `jspecify`, `json-schema-validator`, `archunit-junit6`) with no bytecode. |
| `:bom` | `tayt-platform` | *(none — Java Platform)* | Imports `:parent` and constrains internal modules (`:test`, `:common`, `:api`, `:database`, `:server`, `:integration`) with no bytecode. |
| `:test` | `tayt-library` | `org.larpconnect.tayt.test` | Shared unit-test support library exposing JUnit 6, AssertJ, Mockito, and JSpecify APIs (excluding Testcontainers). |
| `:common` | `tayt-library` | `org.larpconnect.tayt.common` | Shared core library exposing SLF4J, Guava, and JSpecify APIs. |
| `:api` | `tayt-library` | `org.larpconnect.tayt.api` | Canonical OpenAPI `3.1` contract (`openapi.json`), Java 25 `record` DTOs, `GET /healthz` controller and evaluator, explicit `ApiModuleConfiguration` **Module Configuration**, and dual OpenAPI drift guards. |
| `:database` | `tayt-library` | `org.larpconnect.tayt.database` | Explicit `DatabaseModuleConfiguration` **Module Configuration**, `SELECT 1` JDBC health probe and indicator, and focused Spring JDBC / PostgreSQL driver dependencies. |
| `:server` | `tayt-application` | `org.larpconnect.tayt.server` | Spring Boot `4.2.1` **Module Composition Root** (`ServerApplication`) on Java 25 virtual threads, composing `:api` and `:database`, serving public API routes on `:8080`, and isolating Actuator **Liveness Probe** and **Readiness Probe** endpoints on **Internal Management Port** `:8081`. |
| `:integration` | `tayt-library` | `org.larpconnect.tayt.integration` | Exclusive home of ArchUnit structural boundary tests and Cucumber + Testcontainers `ComposeContainer` end-to-end acceptance suites (zero production classes beyond `package-info.java`). |

### Automated Verification Gates

Running `./gradlew check` enforces:

- **Spotless**: Google Java Format (100-character line wrapping) for `.java` files and consistent formatting for `*.gradle.kts` scripts.
- **Checkstyle**: Google Java Style rules plus repository metric limits (`100` char lines, `500` file SLOC, `50` method SLOC, `10` cyclomatic complexity, `200` NPath complexity) with zero warnings allowed (`maxWarnings = 0`).
- **ErrorProne + NullAway**: Compile-time static bug detection and JSpecify **Null-Marked** enforcement across both main and test sources under `org.larpconnect.tayt`.
- **SpotBugs**: Bytecode static analysis at `Effort.MAX` with XML and HTML reports.
- **JUnit 6 + JaCoCo**: Unit tests on JUnit Platform with XML/HTML coverage reports and minimum thresholds of **85% line coverage** and **90% branch coverage**.
- **OpenAPI Drift Guards (`:api` & `:integration`)**: Spring MVC route-parity verification and JSON Schema 2020-12 wire validation against `openapi.json`.
- **ArchUnit & Cucumber Compose Acceptance (`:integration`)**: Structural boundary enforcement (**Package-to-Module Parity**, acyclic dependencies, explicit **Module Configuration**, Testcontainers containment) and end-to-end Docker Compose healthcheck and database verification via Testcontainers `ComposeContainer`.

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

Build the `:server` application distribution:

```bash
./gradlew :server:installDist
```

Run the Spring Boot `:server` locally (public API on `:8080`, Actuator **Liveness Probe** and **Readiness Probe** endpoints on **Internal Management Port** `:8081`):

```bash
./gradlew :server:run
```

### Local Serving Stack

Generate and export an **Ephemeral Credential** for `TAYT_DATABASE_PASSWORD` (required — `compose.yaml` fails closed if it is unset or empty, with no committed fallback password), then build and start the HAProxy **Front Door Proxy** (`:8080`), `:server`, and PostgreSQL 19 + PostGIS `database` on the isolated internal bridge network (keeping `server:8080`, `server:8081`, and `database:5432` private):

```bash
export TAYT_DATABASE_PASSWORD="$(openssl rand -base64 32)"
docker compose up --build
```

Verify `GET /healthz` (which evaluates database connectivity via `SELECT 1` alongside application readiness) through the **Front Door Proxy**:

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

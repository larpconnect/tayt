## Context

**Tayt** currently operates a seven-module Gradle `9.9.4` and Java 25 LTS serving slice (`:parent`, `:bom`, `:test`, `:common`, `:api`, `:server`, `:integration`) running Spring Boot `4.2.1` on virtual threads behind an HAProxy `3.4` **Front Door Proxy** in `compose.yaml`. Public `GET /healthz` on `:server:8080` is evaluated by `DefaultHealthStatusEvaluator` in `:api` against Spring Boot's `HealthContributorRegistry` and `ApplicationAvailability`, while Spring Actuator **Liveness Probe** (`/actuator/health/liveness`) and **Readiness Probe** (`/actuator/health/readiness`) endpoints stay isolated on **Internal Management Port** `:8081`. No database container, JDBC driver, or persistence module exists yet, and `DESIGN.md` still refers to the planned database module by the working placeholder `db` rather than `database`.

Prior in-force repository ADRs reviewed before authoring this design:
- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`): Every Gradle subproject must apply `tayt-platform`, `tayt-library`, or `tayt-application` (inheriting `tayt-common`) with Spotless, Checkstyle (`maxWarnings = 0`), ErrorProne + NullAway (**Null-Marked** JSpecify mode), SpotBugs (`Effort.MAX`), and JaCoCo (`85%` line / `90%` branch) gates intact.
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`): All external coordinates and versions live in `gradle/libs.versions.toml` (**Version Catalog**), external BOMs/constraints in `:parent`, and internal module constraints in `:bom`.
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`): Each Spring-aware library module exposes at most one explicit public `@Configuration(proxyBeanMethods = false)` **Module Configuration** at its root package (`org.larpconnect.tayt.<module>`) without `@ComponentScan` or sibling `@Import`, assembled exclusively at `:server`'s **Module Composition Root**.
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`): `api/src/main/resources/openapi/openapi.json` governs all public HTTP payloads (`200` `{"status": "UP"}` and `500` `{"status": "DOWN"}` with `additionalProperties: false`), enforced via Spring MVC route parity and JSON Schema 2020-12 wire validation.

None of `ADR-0001` through `ADR-0004` requires supersession; this change applies all four directly to introduce `:database` and the PostgreSQL 19 + PostGIS container tier while keeping `openapi.json` unchanged.

### C4 Architecture Views (Strict C4 Notation)

#### Level 2 — C4 Container Diagram (`Tayt` Serving and Database Infrastructure Slice)

```mermaid
flowchart TB
  client["External Client or Uptime Monitor
[External System]
Polls public service availability"]

  cucumber["Cucumber + Testcontainers Runner
[External Test System: JUnit 6 / Cucumber 8.1 / Testcontainers 2.0]
Provisions Ephemeral Credential and verifies Compose health, PostGIS, and edge rules"]

  subgraph taytSystem["Tayt [Software System]"]
    haproxy["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Single HTTP ingress on :8080; forwards public API traffic, denies /actuator/*, and maps 502/503/504 to 500 DOWN JSON"]

    server["Tayt Server Application (server)
[Container: Java 25 LTS / Spring Boot 4.2.1]
Serves public OpenAPI endpoints on :8080 and isolated Actuator operational probes on :8081"]

    database["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 / PostGIS 3.7 on Debian Trixie]
Runs alongside server on internal Compose network (:5432) with PostGIS initialized"]
  end

  client -->|"Requests health status [HTTP/1.1 GET /healthz, JSON]"| haproxy
  cucumber -->|"Verifies /healthz, outage recovery, and /actuator/* denial [HTTP/1.1, JSON]"| haproxy
  cucumber -->|"Inspects PostgreSQL 19+ and PostGIS version & simulates DB outages [Docker Exec / Engine API]"| database
  haproxy -->|"Forwards public API traffic [HTTP/1.1 :8080 GET /healthz, JSON]"| server
  haproxy -->|"Probes JVM process liveness [HTTP/1.1 :8081 GET /actuator/health/liveness]"| server
  server -->|"Executes readiness health query [JDBC / TCP :5432 SELECT 1]"| database
```

#### Level 3 — C4 Component Diagram (`Tayt Server Application` Container)

```mermaid
flowchart TB
  haproxyEdge["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]"]

  pgDatabase["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 + PostGIS 3.7]"]

  subgraph serverContainer["Tayt Server Application [Container: Java 25 LTS / Spring Boot 4.2.1]"]
    compRoot["ServerApplication (:server)
[Component: Spring Boot @SpringBootApplication(proxyBeanMethods = false)]
Module Composition Root; imports ApiModuleConfiguration and DatabaseModuleConfiguration"]

    apiConfig["ApiModuleConfiguration (:api)
[Component: Spring @Configuration(proxyBeanMethods = false)]
Registers HealthzController and DefaultHealthStatusEvaluator"]

    dbConfig["DatabaseModuleConfiguration (:database)
[Component: Spring @Configuration(proxyBeanMethods = false)]
Registers DefaultDatabaseProbe and DatabaseHealthIndicator"]

    healthController["HealthzController (:api)
[Component: Spring MVC @RestController]
Serves GET /healthz on :8080 returning 200 UP or 500 DOWN HealthResponse"]

    healthEvaluator["DefaultHealthStatusEvaluator (:api)
[Component: Thin Health Aggregator]
Aggregates HealthContributorRegistry indicators and ReadinessState"]

    dbHealthIndicator["DatabaseHealthIndicator (:database)
[Component: Spring Boot HealthIndicator]
Adapts DatabaseProbe outcome to Health UP or DOWN without leaking SQL details"]

    dbProbe["DefaultDatabaseProbe (:database)
[Component: IOSP-Lite JDBC Probe]
Executes SELECT 1 through JdbcClient / DataSource and validates result 1"]

    drainIndicator["DrainFileHealthIndicator (:server)
[Component: Spring Boot HealthIndicator]
Monitors /tmp/tayt-drain for graceful operator draining"]

    actuatorMgmt["Internal Actuator Probes
[Component: Spring Boot Actuator (:8081)]
Exposes liveness (livenessState) and readiness (readinessState, drainFile, database)"]
  end

  haproxyEdge -->|"GET /healthz [:8080]"| healthController
  haproxyEdge -->|"GET /actuator/health/liveness [:8081]"| actuatorMgmt
  compRoot -->|"Imports"| apiConfig
  compRoot -->|"Imports"| dbConfig
  compRoot -->|"Registers"| drainIndicator
  apiConfig -->|"Wires"| healthController
  apiConfig -->|"Wires"| healthEvaluator
  dbConfig -->|"Wires"| dbHealthIndicator
  dbConfig -->|"Wires"| dbProbe
  healthController -->|"Evaluates"| healthEvaluator
  healthEvaluator -->|"Queries registered contributors"| dbHealthIndicator
  healthEvaluator -->|"Queries registered contributors"| drainIndicator
  actuatorMgmt -->|"Includes in readiness group only"| dbHealthIndicator
  actuatorMgmt -->|"Includes in readiness group only"| drainIndicator
  dbHealthIndicator -->|"Checks"| dbProbe
  dbProbe -->|"SELECT 1 [JDBC :5432]"| pgDatabase
```

**Diagram Assumptions & Scope Notes:**
- **Container boundaries**: `compose.yaml` runs exactly three containers (`haproxy`, `server`, `database`) on the `tayt-internal` bridge network. Only `haproxy` publishes a host port; `server` (`8080`, `8081`) and `database` (`5432`) remain strictly unexposed on the host.
- **Module decoupling**: `:api` and `:database` have zero compile-time or runtime dependency on each other; `:server` composes both modules, and `DefaultHealthStatusEvaluator` discovers `DatabaseHealthIndicator` dynamically through Spring Boot's `HealthContributorRegistry`.
- **Probe separation**: HAProxy's backend check continues targeting `:8081/actuator/health/liveness` (which excludes `database`), so when `database` stops, `haproxy` continues routing `GET /healthz` to `:server`, and `:server` returns an OpenAPI-valid `500` `{"status": "DOWN"}` response without container restart thrashing.
- **Deferred scope**: Domain tables, schema migration runners (Flyway), Hibernate/JPA, Row-Level Security transaction runners, RabbitMQ, Memcached, S3, and the **Static Web Tier** remain out of scope for this change.

## Goals / Non-Goals

**Goals:**
- Rename `db` to `database` in `DESIGN.md` and expand the Gradle build from seven to eight modules by adding `:database` (`org.larpconnect.tayt.database`) under `tayt-library` (`ADR-0001`, `ADR-0002`).
- Build a native multi-architecture (`linux/amd64` and `linux/arm64`) PostgreSQL `19.0` + PostGIS `3.7` image in `docker/database/` that automatically enables the `postgis` extension on cluster creation and uses PostgreSQL 18+'s `/var/lib/postgresql` volume layout.
- Enforce zero committed database passwords via fail-closed `${TAYT_DATABASE_PASSWORD:?...}` interpolation in `compose.yaml` and per-run `SecureRandom` **Ephemeral Credential** generation in `:integration`.
- Implement `DatabaseModuleConfiguration` (`@Configuration(proxyBeanMethods = false)`) and an **IOSP-Lite** / **Pure Factory Isolation** `SELECT 1` JDBC health check in `:database` (`ADR-0003`), wired into `:server` with `spring.datasource.connection-fetch=lazy` and `spring.datasource.hikari.initialization-fail-timeout=-1`.
- Include the `:database` health contributor in `GET /healthz` and `:8081/actuator/health/readiness` while disabling duplicate auto-configured `db` health checks (`management.health.db.enabled=false`) and keeping `:8081/actuator/health/liveness` independent of PostgreSQL outages.
- Verify the eight-module DAG in ArchUnit and end-to-end PostgreSQL 19+ / PostGIS readiness, port isolation, and database stop/start recovery in Cucumber via Testcontainers `ComposeContainer`.

**Non-Goals:**
- Defining application tables, DDL schemas, or schema migration pipelines (Flyway / `:migration`).
- Adding Hibernate ORM, Spring Data JPA, or multi-tenant Row-Level Security `TransactionTemplate` wrappers before the first schema slice.
- Modifying `api/src/main/resources/openapi/openapi.json` (`GET /healthz` already specifies `200` `{"status": "UP"}` and `500` `{"status": "DOWN"}` with `additionalProperties: false`).
- Deploying production HA PostgreSQL clusters via `compose.yaml` (explicitly excluded for production per `DESIGN.md`).

## Decisions

### 1. Eight-Module DAG (`:database`) and Focused Spring Boot 4.2.1 JDBC Coordinates
- **Choice**: Rename `db` to `database` in `DESIGN.md`, register `:database` (`tayt-library`) in `settings.gradle.kts` and `bom/build.gradle.kts`, and add only the focused JDBC coordinates managed by `spring-boot-dependencies` `4.2.1` to `gradle/libs.versions.toml`:

| Artifact / Image | Version | Scope & Role |
| --- | --- | --- |
| `org.springframework.boot:spring-boot-jdbc` | `4.2.1` (via BOM) | Focused Spring Boot JDBC / `spring-jdbc` API in `:database` |
| `org.springframework.boot:spring-boot-starter-jdbc` | `4.2.1` (via BOM) | HikariCP `7.1.0` + Spring JDBC runtime starter in `:server` |
| `org.mockito:mockito-core`, `org.mockito:mockito-junit-jupiter` | Managed via Spring Boot `4.2.1` BOM | Unit-test mocking exposed via `:test` alongside JUnit 6 and AssertJ |
| `org.postgresql:postgresql` | `42.7.15` (via BOM) | PostgreSQL JDBC driver (`runtimeOnly` in `:database` / `:server`) |
| `postgres` (Docker base image) | `19.0-trixie` | Multi-arch official PostgreSQL 19 Debian Trixie base for `docker/database/Dockerfile` |
| `postgresql-19-postgis-3` (PGDG package) | `3.7.x` (PGDG `trixie-pgdg`) | Native `amd64` + `arm64` PostGIS 3.7 extension and spatial scripts |

  - Module DAG edges:
    - `:database` -> `:common`, `:parent`, `spring-boot-jdbc`, `spring-boot-health`, `jspecify`, `runtimeOnly(postgresql)` (`testImplementation` -> `:test`).
    - `:api` -> unchanged (`:common`, `:parent`; zero dependency on `:database`).
    - `:server` -> `:common`, `:api`, `:database`, `:parent`, `spring-boot-starter-webmvc`, `spring-boot-starter-actuator`, `spring-boot-starter-jdbc`, `runtimeOnly(postgresql)`.
    - `:integration` -> adds `:database` to `testImplementation` and `auditedSiblingModules`, and extends `ArchitectureClasspath` / `ArchitectureIntegrationTest` to enforce `:database` parity, `@NullMarked` coverage, and mutual independence between `:api` and `:database`.
- **Rationale**: Keeps `:database` lightweight and completely free of WebMVC, Hibernate, or Flyway dependencies until needed, preserves `ADR-0001` and `ADR-0002` with zero `build-logic` modifications, and aligns documentation and module names around the explicit `:database` identifier.
- **Alternatives considered**:
  - *Wiring JDBC directly inside `:server` without `:database`*: Deferring the module boundary would force datasource and health logic into the application composition root only to refactor it out in the next slice.
  - *Pulling `spring-boot-starter-data-jpa` or `hibernate-core` now*: Violates `specs/module-dependency-graph/spec.md`'s active-slice dependency constraint because no entities or schemas exist yet.

### 2. Multi-Architecture `docker/database/Dockerfile` on `postgres:19.0-trixie` + PGDG PostGIS 3.7
- **Choice**: Build the `database` service from `docker/database/Dockerfile` starting `FROM postgres:19.0-trixie`:
  - Accept `ARG EXTRA_CA_CERT_PEM=""` (matching `docker/server/Dockerfile`, installing the certificate and running `update-ca-certificates` *before* any `apt-get update` so builds behind corporate/sandbox TLS-inspecting proxies trust HTTPS PGDG repositories). In `docker/server/Dockerfile`, also accept optional `ARG MAVEN_CENTRAL_MIRROR_URL=""` read from `System.getenv(...)` by a static Gradle init script (with zero shell interpolation into Groovy and strict `http`/`https` URI scheme validation) for rate-limited or air-gapped CI builds.
  - Install `postgresql-19`, `postgresql-client-19`, `postgresql-19-postgis-3`, and `postgresql-19-postgis-3-scripts` from the preconfigured PGDG `trixie-pgdg` repository in a single layer and clean `/var/lib/apt/lists/*` (upgrading `postgresql-19` alongside `postgresql-19-postgis-3` prevents minor-version symbol skew between the base image's `postgres` binary and PGDG's latest `postgis-3.so`).
  - Copy `docker/database/initdb/10-postgis.sql` (`CREATE EXTENSION IF NOT EXISTS postgis;`) into `/docker-entrypoint-initdb.d/` with `0644` permissions so the default application database (`tayt`) has PostGIS enabled out of the box.
  - Mount a named Compose volume at `/var/lib/postgresql` (honoring PostgreSQL 18+'s `pg_ctlcluster`-compatible `PGDATA=/var/lib/postgresql/19/docker` layout rather than the legacy pre-18 `/var/lib/postgresql/data` mount path that causes PostgreSQL 18+ entrypoints to exit with an error).
- **Rationale**: Upstream `postgis/postgis:18-3.7` and `postgis/postgis:19-3.7` publish `linux/amd64` manifests only, breaking native `linux/arm64` developer machines and ARM CI runners. Official `postgres:19.0-trixie` + PGDG `postgresql-19-postgis-3` provides verified native `amd64` and `arm64` packages on PostgreSQL 19, giving the longest LTS support runway while matching the `docker/<service>/Dockerfile` pattern established by `docker/haproxy/` and `docker/server/`.
- **Alternatives considered**:
  - *Using `postgis/postgis:19-3.7` directly*: `linux/amd64`-only manifest requires slow QEMU emulation on Apple Silicon / ARM64 hosts.
  - *Using `postgres:18.7-trixie`*: Satisfies `18+`, but starting greenfield on `19.0-trixie` avoids an unnecessary major-version `pg_upgrade` cycle before `1.0`.

### 3. Fail-Closed `TAYT_DATABASE_PASSWORD` and Per-Run `SecureRandom` Ephemeral Credentials
- **Choice**:
  - In `compose.yaml`, configure `database` (`POSTGRES_DB: ${TAYT_DATABASE_NAME:-tayt}`, `POSTGRES_USER: ${TAYT_DATABASE_USERNAME:-tayt}`, `POSTGRES_PASSWORD: ${TAYT_DATABASE_PASSWORD:?TAYT_DATABASE_PASSWORD must be set}`) and `server` (`TAYT_DATABASE_URL: jdbc:postgresql://database:5432/${TAYT_DATABASE_NAME:-tayt}`, `TAYT_DATABASE_USERNAME: ${TAYT_DATABASE_USERNAME:-tayt}`, `TAYT_DATABASE_PASSWORD: ${TAYT_DATABASE_PASSWORD:?TAYT_DATABASE_PASSWORD must be set}`).
  - Add a Compose-level `healthcheck` on `database` (`pg_isready -U "$${POSTGRES_USER}" -d "$${POSTGRES_DB}"` with short startup polling) and `depends_on` ordering while still keeping `:server` resilient if `database` restarts or starts late.
  - In `:integration`'s `ServingStackFixture`, generate a 256-bit URL-safe Base64 **Ephemeral Credential** per test run using `java.security.SecureRandom` and pass it via `.withEnv("TAYT_DATABASE_PASSWORD", ephemeralPassword)` to `ComposeContainer` (unless explicitly overridden).
- **Rationale**: Eliminates static/default passwords anywhere in version control in strict compliance with `glossary/technical.md`'s **Ephemeral Credential** definition, while keeping `./gradlew check` completely zero-configuration for developers and CI.
- **Alternatives considered**:
  - *Fallback `${TAYT_DATABASE_PASSWORD:-tayt}` in `compose.yaml`*: Convenient for bare `docker compose up`, but Normalization of Deviance routinely carries Compose default passwords into self-hosted deployments.

### 4. Explicit `DatabaseModuleConfiguration`, IOSP-Lite `SELECT 1` Probe, and Readiness Isolation
- **Choice**:
  - `org.larpconnect.tayt.database.DatabaseModuleConfiguration` (`@Configuration(proxyBeanMethods = false)`) explicitly wires:
    - `DatabaseProbe` (`DefaultDatabaseProbe` in `org.larpconnect.tayt.database.health`), an **IOSP-Lite** and **Pure Factory Isolation** component wrapping `JdbcClient` (or `DataSource`) that executes `SELECT 1` (`Integer.class`) and evaluates whether the returned value equals `1`, catching `DataAccessException` / `SQLException` cleanly and returning a boolean / typed status without mixing orchestration and JDBC calls in the same method.
    - `@Bean("databaseHealthIndicator") HealthIndicator databaseHealthIndicator(DatabaseProbe databaseProbe)` (`DatabaseHealthIndicator` in `org.larpconnect.tayt.database.health`), mapping probe success to `Health.up().build()` and failure/exception to `Health.down().build()`.
  - `ServerApplication` updates `@Import({ApiModuleConfiguration.class, DatabaseModuleConfiguration.class})`.
  - `server/src/main/resources/application.properties` configures:
    - `spring.datasource.url=${TAYT_DATABASE_URL:jdbc:postgresql://localhost:5432/tayt}`
    - `spring.datasource.username=${TAYT_DATABASE_USERNAME:tayt}`
    - `spring.datasource.password=${TAYT_DATABASE_PASSWORD:}`
    - `spring.datasource.driver-class-name=org.postgresql.Driver`
    - `spring.datasource.connection-fetch=lazy` (Spring Boot 4.1+ `LazyConnectionDataSourceProxy` wrapping per `tayt-spring`)
    - `spring.datasource.hikari.initialization-fail-timeout=-1`, bounded `connection-timeout=2000` / `validation-timeout=1000`, and `spring.jdbc.template.query-timeout=2s` so failed or stalled health probes return `500` `{"status": "DOWN"}` promptly well inside HAProxy's `10s` server timeout instead of blocking virtual threads.
    - `management.health.db.enabled=false` (preventing Spring Boot's default `DataSourceHealthContributorAutoConfiguration` from registering a redundant `db` contributor alongside `databaseHealthIndicator`).
    - `management.endpoint.health.group.readiness.include=readinessState,drainFile,database` (matching Spring Boot's stripped contributor name `database`, verified by unit/slice test in `:server`).
- **Rationale**:
  - Satisfies `ADR-0003` (explicit module configuration, no component scanning, downward-only package dependencies from `org.larpconnect.tayt.database` -> `org.larpconnect.tayt.database.health`).
  - Executes `SELECT 1` deterministically as requested rather than relying on driver-specific `Connection.isValid` defaults.
  - Keeps `/actuator/health/liveness` strictly tied to JVM `livenessState` so stopping `database` degrades `/healthz` (`500` `{"status": "DOWN"}`) and `/actuator/health/readiness` (`503`) without causing HAProxy or container orchestrators to mark the `:server` JVM dead.
- **Alternatives considered**:
  - *Relying on Spring Boot's auto-configured `DataSourceHealthIndicator`*: Obscures `:database`'s explicit bean contribution under `ADR-0003` and leaves `:database` as an empty pass-through module with no testable **IOSP-Lite** health logic.
  - *Including `database` in `/actuator/health/liveness`*: Would cause HAProxy's `:8081/actuator/health/liveness` check to mark `server` down during transient DB restarts and trigger container restart storms in orchestrators.

### 5. Fast Mockito-Backed `:database` / `:server` Unit Tests and `:integration` Compose Verification
- **Choice**:
  - Because `org.testcontainers..` is strictly banned outside `:integration` and adding an unrequested embedded database engine (such as H2) would bloat the **Version Catalog**, `:database` and `:server` unit tests use BOM-managed Mockito (`@ExtendWith(MockitoExtension.class)` + `@Mock` and Spring's `@MockitoBean`) with zero `java.lang.reflect.Proxy` harnesses:
    - In `:database`, unit tests exercise `DefaultDatabaseProbe` (covering `1`, non-`1`, empty result, and `DataAccessException` branches against `@Mock JdbcClient`), `DatabaseHealthIndicator`, and `DatabaseModuleConfiguration` to exceed the `85%` line / `90%` branch JaCoCo gate.
    - In `:server`, `ServerApplicationTest` uses `@MockitoBean(types = JdbcClient.class, answers = Answers.RETURNS_DEEP_STUBS)` so `@SpringBootTest` tests real `LazyConnectionDataSourceProxy` wiring and real `DatabaseModuleConfiguration` -> `DefaultDatabaseProbe` (`SELECT 1`) -> `DatabaseHealthIndicator` -> `DefaultHealthStatusEvaluator` -> `GET /healthz` and `:8081/actuator/health/readiness` across both healthy (`200` `UP`) and database-down (`500` `DOWN`, `:8081` readiness `503`, `:8081` liveness `200`) states, while `ServerApplication.main(...)` non-web startup test continues passing without a live PostgreSQL socket thanks to `connection-fetch=lazy` and `initialization-fail-timeout=-1`.
  - In `:integration`:
    - Update `docker/server/Dockerfile` to copy `database/build.gradle.kts` in the cached dependency layer and `database/src/main` in the compile layer.
    - Update `ArchitectureClasspath` and `ArchitectureIntegrationTest` to include `database` in `MODULE_SOURCE_PATTERN`, module parity checks, `@NullMarked` root/subpackage checks, library `@Configuration` checks, and DAG rules (`forbidModuleDeps("database", "api", "server", "integration", "test")` and `forbidModuleDeps("api", "database", "server", "integration", "test")`).
    - Extend `ServingStackFixture` and `healthcheck.feature` / `database.feature` step definitions to:
      1. Assert `database` publishes zero host ports (alongside `server`).
      2. Execute `psql` inside the `database` container verifying PostgreSQL major version `>= 19` (`SHOW server_version_num;`) and PostGIS availability (`SELECT PostGIS_Version();`) on the initialized `tayt` database.
      3. Stop the `database` container while keeping `server` and `haproxy` running, asserting `GET /healthz` returns OpenAPI-valid `500` `{"status": "DOWN"}`, `:8081/actuator/health/readiness` returns `503`, and `:8081/actuator/health/liveness` stays `200`; then restart `database` and assert automatic recovery to `200` `{"status": "UP"}`.
      4. Verify `docker compose -f compose.yaml --env-file /dev/null config` without `TAYT_DATABASE_PASSWORD` fails closed with a bounded timeout.
- **Rationale**: Maintains millisecond unit/slice tests in `:database` and `:server` with zero reflection boilerplate, zero Testcontainers leakage, and zero unrequested H2 dependencies, while testing the real PostgreSQL 19 + PostGIS container image, JDBC driver, HikariCP pool recovery, and Compose wiring end-to-end in `:integration`.
- **Alternatives considered**:
  - *Adding H2 (`com.h2database:h2`) for `:database` and `:server` tests*: Introduces a second SQL dialect/engine never used in production and unnecessary for verifying a `SELECT 1` probe.
  - *Custom `java.lang.reflect.Proxy` JDBC harnesses*: Adds fragile reflection code and triggers Human-in-the-Loop review gates when Mockito cleanly covers the `JdbcClient` seam.

## Risks / Trade-offs

- **[HikariCP default `30s` `connectionTimeout` or stalled JDBC statement execution could exceed HAProxy's `10s` `timeout server` during a database outage, turning `:server`'s `500` JSON into a proxy `504` timeout]** -> Configure `spring.datasource.hikari.connection-timeout=2000`, `spring.datasource.hikari.validation-timeout=1000`, and `spring.jdbc.template.query-timeout=2s` in `server/src/main/resources/application.properties` so `SELECT 1` fails fast (`<= 2s`) and `:server` returns its own OpenAPI-valid `500` `{"status": "DOWN"}` response promptly.
- **[PostgreSQL 18+ `/var/lib/postgresql` volume path breaking change]** -> Mount the Compose named volume at `/var/lib/postgresql` (never `/var/lib/postgresql/data`) in `compose.yaml` to match official PostgreSQL 18/19 image expectations.
- **[PGDG minor-version skew between `postgres:19.0-trixie` base image and `postgresql-19-postgis-3` apt package]** -> Install `postgresql-19` and `postgresql-client-19` alongside `postgresql-19-postgis-3` in the same `apt-get install` command inside `docker/database/Dockerfile` so server binaries and `postgis-3.so` always match the same PGDG build.
- **[Spring Boot health contributor bean-name stripping (`databaseHealthIndicator` -> `database`) causing readiness group mismatch]** -> Spring Boot's `HealthContributorNameGenerator` strips the `HealthIndicator` suffix (`databaseHealthIndicator` -> `database`); configure `management.endpoint.health.group.readiness.include=readinessState,drainFile,database` and assert readiness `200` / `503` transitions explicitly in `ServerApplicationTest` and Cucumber scenarios.
- **[Database container state leakage across Cucumber scenarios]** -> Extend `ServingStackFixture.restoreHealthyBaseline()` to ensure both `database` and `server` containers are running, remove `/tmp/tayt-drain`, and poll `GET /healthz` until `200` `{"status": "UP"}` returns.

## Migration Plan

1. Update `DESIGN.md` (`db` -> `database`) and register `:database` + focused Spring JDBC / PostgreSQL driver coordinates across `settings.gradle.kts`, `gradle/libs.versions.toml`, `parent/build.gradle.kts`, and `bom/build.gradle.kts`.
2. Implement `:database` (`DatabaseModuleConfiguration`, `DatabaseProbe`, `DefaultDatabaseProbe`, `DatabaseHealthIndicator`, and unit tests) in parallel with `docker/database/` (`Dockerfile` + `10-postgis.sql`), `docker/server/Dockerfile`, `compose.yaml`, and `README.md`.
3. Wire `:database` into `:server` (`ServerApplication`, `application.properties`, and `ServerApplicationTest`) and verify `./gradlew :database:check :server:check :server:installDist`.
4. Update `:integration` (`build.gradle.kts`, ArchUnit eight-module DAG checks, `ServingStackFixture` **Ephemeral Credential** + database container lifecycle helpers, and Cucumber scenarios) and run `./gradlew check build`.
5. Rollback, if ever required before schema slices land, is a clean Git revert and `docker compose down -v --rmi local`.

## Open Questions

None. All four in-force repository ADRs (`ADR-0001` through `ADR-0004`) remain valid without supersession. Durable persistence architecture decisions for schema migrations, ORM/query layers, and PostgreSQL Row-Level Security transaction boundaries are intentionally deferred to upcoming schema and multitenancy changes.

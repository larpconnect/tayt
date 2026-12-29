## Context

Runtime configuration across **Tayt** (**Skein**) currently lives in `server/src/main/resources/application.properties` and uses manual `${TAYT_...}` environment-variable bridges (`tayt.database.url=${TAYT_DATABASE_URL:...}`, `tayt.auth.public-base-url=${TAYT_PUBLIC_BASE_URL:...}`, `tayt.auth.google.*`, and bespoke `TAYT_OTEL_*` aliases), wired into Spring beans via multi-parameter `@Value` factory methods (`DatabaseModuleConfiguration#databaseConnectionSettings` taking 11 `@Value` parameters, `ServerApplication#googleOidcSettings` taking 6 `@Value` parameters, and `ApiModuleConfiguration#authHttpSettings` taking 4 `@Value` parameters). In parallel, `compose.yaml` forwards eleven `TAYT_*` environment variables into the `server` container solely so optional OAuth, public-origin, and username overrides reach `:server`.

Before introducing multi-mode **Studio** registration (`ADMIN_ONLY`, `INVITE_ONLY`, `ADMIN_APPROVAL`, `SELF_SERVE`), per-**User** creation limits, and bootstrap operator configuration, **Tayt** needs a clean, hierarchical, file-first configuration model that eliminates environment-variable sprawl while preserving `ADR-0003` module isolation and `ADR-0005` DDL credential scrubbing.

Prior repository ADRs reviewed before authoring this design (`ADR-0001` through `ADR-0015`, highest existing sequence number `0015`):
- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`, in force): Enforces Spotless, Checkstyle (`500` file SLOC, `50` method SLOC, `10` cyclomatic complexity, `200` NPath complexity), ErrorProne + NullAway (**Null-Marked**), SpotBugs + FindSecBugs, and JaCoCo (`85%` line / `90%` branch).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`, in force): Centralizes third-party dependency coordinates in `gradle/libs.versions.toml` (**Version Catalog**) constrained via `:parent` and `:bom` **Java Platforms** (SnakeYAML and `org.springframework.boot` `@ConfigurationProperties` / `Binder` are already BOM-managed on `:server`, `:api`, and `:database` classpaths with zero new dependencies).
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`, in force): Confines each library module (`:api`, `:database`) to at most one explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** at its root package (`org.larpconnect.tayt.<module>`), forbids broad `@ComponentScan` and sibling `@Import`, and requires standalone module slice testability without booting `:server`.
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`, in force): Governs `api/src/main/resources/openapi/openapi.json`, Java 25 `record` DTOs, route-parity checks, and wire validation (untouched on the HTTP wire by internal configuration refactoring).
- `adr/0005-standalone-spring-free-flyway-migration-cli.md` (`accepted`, in force): Executes Flyway migrations in the Spring-free `:migration` CLI inside `docker/server/entrypoint.sh`, scrubbing `TAYT_DATABASE_MIGRATION_*` from the environment before `exec`-ing `:server` as PID 1 so `:server` never holds DDL credentials.
- `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` (`accepted`, in force): Establishes `tayt` (DDL), `tayt_admin` (`@AdminDatabase` HikariCP pool), and `tayt_user` (`@Primary` RLS HikariCP pool) with fail-closed container role passwords.
- `adr/0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md` (`accepted`, in force) and `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md` (`accepted`, in force): Govern `:frontend`, Caddy **Static Web Tier**, and HAProxy **Front Door Proxy** split routing.
- `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md` (`accepted`, in force), `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md` (`accepted`, in force), `adr/0013-adopt-google-aip-resource-oriented-http-json-conventions-under-api-v1.md` (`accepted`, in force), and `adr/0014-expose-read-only-admin-tables-to-userland-and-decompose-optional-profile-facts.md` (`accepted`, in force): Govern 3NF–5NF schema layout, UUIDv7/UUIDv4 identifiers, and `/api/v1` Google AIP conventions.
- `adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md` (`accepted`, superseded by `ADR-0015`, preserved byte-identical).
- `adr/0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md` (`accepted`, in force): Standardizes `:server` ECS JSON stdout logging (`logging.structured.format.console`) and quiet-by-default OpenTelemetry `management.*` correlation.
- `adr/0015-adopt-spring-security-filter-chain-spa-csrf-and-hashed-admin-storage-spis.md` (`accepted, supersedes ADR-0010`, in force): Governs `:server`'s Spring Security 7 `SecurityFilterChain`, optional-at-boot Google OIDC settings, and `tayt_session` / `XSRF-TOKEN` cookie security derived from `publicBaseUrl`.

### C4 Architecture Views (Strict C4 Notation)

#### Level 2 — C4 Container Diagram (`Tayt` Layered YAML & Secret-Tree Configuration Slice)

```mermaid
flowchart TB
  operatorActor["Instance Operator / Compose Runner
[Person / External Orchestrator]
Supplies four fail-closed DB role passwords and optional mounted /etc/tayt/tayt.yaml + /run/secrets/tayt/ files"]

  cucumberRunner["Cucumber + Testcontainers Runner (:integration)
[External Test System: JUnit 6 / Cucumber / Testcontainers / ArchUnit]
Mounts ephemeral /etc/tayt/tayt.yaml and /run/secrets/tayt/ into server, drives Chromium OIDC flows, and audits @Value / @ConfigurationPropertiesScan bans"]

  subgraph hostConfig["External Configuration Mounts [Host / Secret Store]"]
    yamlFile["Instance YAML Config (/etc/tayt/tayt.yaml)
[Configuration File: YAML]
Holds non-secret instance settings (tayt.public-base-url, OIDC client-id & issuer-uri, timeouts, future Studio modes)"]

    secretsTree["Secret Tree (/run/secrets/tayt/*)
[Secret Directory: Spring Boot configtree]
Holds file-backed credentials (tayt.auth.google.client-secret, optional DB passwords) outside process env"]
  end

  subgraph taytSystem["Tayt [Software System]"]
    haproxy["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Routes /healthz and /api/* to server:8080 and static assets to frontend:8080"]

    frontendStatic["Static Web Tier (frontend)
[Container: Caddy 2.11 Alpine, non-root & read-only]
Serves compiled SolidJS App bundle"]

    migrationCli["Pre-Launch Migration CLI (:migration)
[Container Process: Standalone Java 25 Flyway CLI]
Reads TAYT_DATABASE_URL and TAYT_DATABASE_MIGRATION_* inside entrypoint.sh; scrubbed via unset before :server execs"]

    serverApp["Tayt Runtime Server (:server)
[Container Process: Java 25 LTS / Spring Boot 4.2 PID 1]
Loads classpath:application.yaml -> optional:/etc/tayt/tayt.yaml -> optional:configtree:/run/secrets/tayt/ -> relaxed TAYT_* env overrides"]

    database["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 + PostGIS 3.7]
Authenticates tayt (DDL), tayt_admin (@AdminDatabase), and tayt_user (@Primary RLS)"]
  end

  operatorActor -->|"Provisions env DB passwords & mounts config/secrets"| serverApp
  operatorActor -->|"Provisions TAYT_DATABASE_MIGRATION_PASSWORD (scrubbed pre-exec)"| migrationCli
  yamlFile -.->|"Read at startup (optional:file)"| serverApp
  secretsTree -.->|"Read at startup (optional:configtree)"| serverApp
  migrationCli -->|"Executes V1..V4 DDL as role tayt [JDBC :5432]"| database
  haproxy -->|"Forwards / and static assets [HTTP :8080]"| frontendStatic
  haproxy -->|"Forwards /healthz, /api/* [:8080] & probes [:8081]"| serverApp
  serverApp -->|"Dual-pool runtime queries as tayt_admin & tayt_user [JDBC :5432]"| database
  cucumberRunner -->|"Generates ephemeral mounts & verifies stack"| haproxy
```

#### Level 3 — C4 Component Diagram (`:server`, `:api`, and `:database` Explicit `@ConfigurationProperties` Binding)

```mermaid
flowchart TB
  configSources["Spring Boot ConfigData Environment
[Component: Spring Boot 4.2 Environment & Binder]
Merges classpath:application.yaml, optional:/etc/tayt/tayt.yaml, optional:configtree:/run/secrets/tayt/, and relaxed env/CLI overrides"]

  subgraph serverJvm["Runtime Server Process (:server — Spring Boot 4.2 on Java 25 Virtual Threads)"]
    subgraph serverMod[":server Module Composition Root (org.larpconnect.tayt.server)"]
      serverAppComp["ServerApplication
[Component: @SpringBootApplication(proxyBeanMethods = false)]
Imports ApiModuleConfiguration, DatabaseModuleConfiguration, and TaytSecurityConfiguration; registers HealthProperties and GoogleOidcProperties via @EnableConfigurationProperties"]

      serverProps["HealthProperties & GoogleOidcProperties
[Component: @NullMarked @ConfigurationProperties Java 25 Records]
Binds tayt.health.drain-file and tayt.auth.google.* without @Value; projects validated GoogleOidcSettings & DrainFileHealthIndicator"]
    end

    subgraph apiMod[":api Module (org.larpconnect.tayt.api)"]
      apiConfig["ApiModuleConfiguration
[Component: @Configuration(proxyBeanMethods = false)]
Registers ApiProperties via @EnableConfigurationProperties for standalone @WebMvcTest slices and full server runs"]

      apiProps["ApiProperties -> AuthHttpSettings
[Component: @ConfigurationProperties Record -> Spring-Free @Immutable Record]
Binds tayt.public-base-url, tayt.auth.session.*, and tayt.auth.oauth-state.* into validated AuthHttpSettings"]
    end

    subgraph dbMod[":database Module (org.larpconnect.tayt.database)"]
      dbConfig["DatabaseModuleConfiguration
[Component: @Configuration(proxyBeanMethods = false)]
Registers DatabaseProperties via @EnableConfigurationProperties without @ConfigurationPropertiesScan"]

      dbProps["DatabaseProperties -> DatabaseConnectionSettings
[Component: @ConfigurationProperties Record -> Spring-Free @Immutable Record]
Binds tayt.database.* (Duration connection, validation, query, and health-probe cache TTLs) into redacted DatabaseConnectionSettings"]
    end
  end

  configSources -->|"Constructor-binds tayt.health.* & tayt.auth.google.*"| serverProps
  configSources -->|"Constructor-binds tayt.public-base-url & tayt.auth.{session,oauth-state}.*"| apiProps
  configSources -->|"Constructor-binds tayt.database.*"| dbProps
  serverAppComp -->|"Creates beans from"| serverProps
  serverAppComp -->|"@Imports"| apiConfig
  serverAppComp -->|"@Imports"| dbConfig
  apiConfig -->|"Projects"| apiProps
  dbConfig -->|"Projects"| dbProps
```

## Goals / Non-Goals

**Goals:**
- Replace `server/src/main/resources/application.properties` with `server/src/main/resources/application.yaml` defining clean hierarchical defaults and `spring.config.import` layers for `optional:file:${TAYT_CONFIG_FILE:/etc/tayt/tayt.yaml}` and `optional:configtree:${TAYT_SECRETS_DIR:/run/secrets/tayt}/` with zero manual `${TAYT_...}` bridges.
- Normalize `tayt.*` keys pre-beta (`tayt.public-base-url` at top level, `java.time.Duration` database timeouts, and standard `management.*` OpenTelemetry keys without `TAYT_OTEL_*` wrappers) so Spring Boot relaxed binding maps `TAYT_*` environment overrides 1:1 automatically.
- Eliminate every `@Value` parameter across `:api`, `:database`, and `:server` in favor of explicit `@EnableConfigurationProperties` immutable **Null-Marked** Java 25 `record`s projecting into Spring-annotation-free validated `*Settings` `record`s, enforced by ArchUnit rules forbidding `@Value` and `@ConfigurationPropertiesScan` in production classes.
- Simplify `compose.yaml` `server.environment` to container-wiring essentials (`TAYT_DATABASE_URL` and fail-closed database role passwords), and exercise mounted `/etc/tayt/tayt.yaml` and `/run/secrets/tayt/` end-to-end in `:integration` Cucumber tests.

**Non-Goals:**
- Introducing Spring or YAML parsing libraries into `:migration` (`ADR-0005` keeps `:migration` strictly Spring-free and isolates `TAYT_DATABASE_MIGRATION_*` from `:server`'s config files).
- Introducing third-party configuration parsers (`com.typesafe:config` HOCON or Jackson TOML `PropertySourceLoader` plugins) outside Spring Boot's native SnakeYAML and `configtree` loaders.
- Building database-backed runtime configuration UI/APIs or **Studio** registration settings in this change (those land in the subsequent **Studio** registration change).

## Decisions

### Decision 1: Layered Native Spring Boot YAML + `optional:file` + `optional:configtree` Over HOCON, TOML, or `${TAYT_...}` Property Bridges

`server/src/main/resources/application.yaml` becomes the sole packaged configuration file for `:server`, declaring:

```yaml
spring:
  application:
    name: tayt-server
  config:
    import:
      - "optional:file:${TAYT_CONFIG_FILE:/etc/tayt/tayt.yaml}"
      - "optional:configtree:${TAYT_SECRETS_DIR:/run/secrets/tayt}/"
```

Because `spring.config.import` entries are processed in declaration order with later imports taking precedence over earlier ones—and Spring Boot's standard `SystemEnvironmentPropertySource` and command-line arguments remain higher-precedence than `ConfigData` files—effective runtime precedence (lowest to highest) is:
1. `classpath:application.yaml` (packaged defaults)
2. `optional:file:${TAYT_CONFIG_FILE:/etc/tayt/tayt.yaml}` (mounted instance YAML configuration)
3. `optional:configtree:${TAYT_SECRETS_DIR:/run/secrets/tayt}/` (mounted secret files such as `/run/secrets/tayt/tayt.auth.google.client-secret` or `/run/secrets/tayt/tayt.database.admin.password`, isolated from Kubernetes `/run/secrets/kubernetes.io/serviceaccount` and shared platform secrets)
4. Standard Spring Boot relaxed-binding `TAYT_*` environment variables and `--tayt.*` CLI flags

- **Why over Lightbend/Typesafe Config (`com.typesafe:config`) or TOML**: Spring sits first in `AGENTS.md`'s ordered library ecosystem preferences, already ships SnakeYAML and `configtree:` on `:server`'s classpath with zero new **Version Catalog** dependencies (`ADR-0002`), natively supports `${other.property}` self-references, `Duration` literals (`2s`, `10m`, `24h`, `PT2S`), lists, maps, and JDK 25 AOT-compatible constructor binding, whereas `com.typesafe:config` is largely maintenance-only upstream and TOML requires custom `PropertySourceLoader` plumbing.
- **Why over keeping `${TAYT_...}` placeholders in `application.properties`**: Manual `${TAYT_...}` bridges obscure defaults, invite irregular variable names (`TAYT_PUBLIC_BASE_URL` vs. `tayt.auth.public-base-url`), and encourage passing every new feature flag through `compose.yaml` `environment:` blocks instead of a structured config file.

### Decision 2: Module-Scoped `@EnableConfigurationProperties` Java 25 `record`s Projecting Into Spring-Free `@Immutable` `*Settings` Records

Rather than centralizing all `tayt.*` binding inside `:server` or annotating domain/port `*Settings` records directly with Spring Boot annotations, each Spring-wired module owns a small `@NullMarked` `@ConfigurationProperties` `record` tree registered explicitly via `@EnableConfigurationProperties(...)` on its **Module Configuration** / **Module Composition Root**:

- **`:api` (`ApiModuleConfiguration`)**: Registers `@ConfigurationProperties("tayt")` `ApiProperties` in `org.larpconnect.tayt.api` (binding `publicBaseUrl` defaulted to `http://localhost:8080`, plus nested `auth.session.{cookieName, ttl}` and `auth.oauthState.cookieName` via `@DefaultValue`) and projects it in a pure factory/mapper into the existing Spring-free `@Immutable` `AuthHttpSettings` `record`. Spring Boot's default `ignoreUnknownFields = true` allows `ApiProperties` to bind `tayt.public-base-url` and `tayt.auth.{session,oauth-state}.*` cleanly while ignoring sibling `tayt.database.*`, `tayt.health.*`, and `tayt.profile.*` subtrees.
- **`:database` (`DatabaseModuleConfiguration`)**: Registers `@ConfigurationProperties(prefix = "tayt.database", ignoreUnknownFields = false)` `DatabaseProperties` (with nested `UserPool` and `AdminPool`, `Hikari` for `initializationFailTimeoutMs = -1`, `connectionTimeout = 2s`, `validationTimeout = 1s`, `queryTimeout = 2s`, and `HealthProbe` for `cacheTtl = 1s`) and projects it into `DatabaseConnectionSettings` and `DatabaseProbe`.
- **`:server` (`ServerApplication`)**: Registers `@ConfigurationProperties(prefix = "tayt.health", ignoreUnknownFields = false)` `HealthProperties` (`drainFile = /tmp/tayt-drain`) and `@ConfigurationProperties(prefix = "tayt.auth.google", ignoreUnknownFields = false)` `GoogleOidcProperties` (`clientId = ""`, `clientSecret = ""`, `issuerUri = https://accounts.google.com`, `authorizationRequestTtl = 10m`, `httpConnectTimeout = 5s`, `httpReadTimeout = 5s`), projecting into `DrainFileHealthIndicator` and `GoogleOidcSettings`, alongside `ConfigurationStartupGuard` failing closed on explicitly configured missing external paths, misplaced migration/superuser keys, or bulkhead concurrency ceilings `>= tayt.database.admin.max-pool-size`. Compile-time annotation expressions on `@ConcurrencyLimit(limitString = "${tayt....}")` and `@Scheduled(... = "${tayt....}")` continue reading their `application.yaml` / `tayt.yaml` keys from Spring's `Environment`.

- **Why over a single monolithic `TaytProperties` in `:server`**: Centralizing all binding in `:server` would break standalone `:api` `@WebMvcTest` slices and `:database` module tests that import `ApiModuleConfiguration` or `DatabaseModuleConfiguration` directly without booting `:server` (`ADR-0003`).
- **Why over `@ConfigurationPropertiesScan`**: Explicit `@EnableConfigurationProperties` avoids classpath scanning, stays visible in each module's single `@Configuration(proxyBeanMethods = false)` entry point, and is statically enforced in `:integration` ArchUnit alongside a production-wide ban on `@Value` and `@ConfigurationPropertiesScan`.
- **Why keep `*Settings` `record`s Spring-annotation-free**: `AuthHttpSettings`, `DatabaseConnectionSettings`, and `GoogleOidcSettings` retain compact-constructor invariant validation, millisecond/second conversion bounds, and `[REDACTED]` `toString()` formatting testable in pure JUnit 6 unit tests without Spring context startup.

### Decision 3: Pre-Beta Property Key and `Duration` Normalization

With zero production/beta backwards-compatibility constraints yet, we normalize all inconsistent property names and timeout units in one clean cut:
- `tayt.auth.public-base-url` -> `tayt.public-base-url` (so `TAYT_PUBLIC_BASE_URL` maps 1:1 via standard Spring relaxed binding and is shared cleanly by OAuth redirects, cookie security, CSRF origin checks, and upcoming **Studio** magic-link invite URLs).
- `tayt.database.hikari.connection-timeout-ms` (`2000`) -> `tayt.database.hikari.connection-timeout` (`2s`, `Duration`).
- `tayt.database.hikari.validation-timeout-ms` (`1000`) -> `tayt.database.hikari.validation-timeout` (`1s`, `Duration`).
- `tayt.database.query-timeout-seconds` (`2`) -> `tayt.database.query-timeout` (`2s`, `Duration`, converted with overflow/sub-second bounds checking to positive whole JDBC seconds).
- `tayt.database.hikari.initialization-fail-timeout` (`-1`) -> `tayt.database.hikari.initialization-fail-timeout-ms` (`-1`, `long`, preserving HikariCP's negative `-1` "do not fail pool creation on unreachable DB" sentinel explicitly).
- Custom `TAYT_OTEL_*` placeholders are removed in favor of standard `management.tracing.sampling.probability`, `management.tracing.export.otlp.enabled`, `management.otlp.metrics.export.enabled`, and `management.logging.export.otlp.enabled` keys in `application.yaml`.

### Decision 4: Preserve `:migration` Credential Isolation and Verify External YAML + Secret Tree in `:integration`

- **Least-Privilege Boundary (`ADR-0005`, `ADR-0006`)**: `compose.yaml` keeps only `TAYT_DATABASE_URL`, `TAYT_DATABASE_MIGRATION_PASSWORD` (scrubbed by `docker/server/entrypoint.sh` before `exec`-ing `:server`), `TAYT_DATABASE_ADMIN_PASSWORD`, and `TAYT_DATABASE_USER_PASSWORD` in `server.environment` (and `TAYT_DATABASE_SUPERUSER_PASSWORD` only on `database`). `compose.yaml` intentionally avoids bind-mounting a host `/etc/tayt/tayt.yaml` path by default because Docker Engine creates an empty directory if a bind-mounted host file does not exist; operators and overrides mount `/etc/tayt/tayt.yaml` or `/run/secrets/tayt/` owned by the pinned `10001:10001` server UID/GID with `0400` permissions via a `compose.override.yaml` or deployment manifest when needed.
- **End-to-End Integration Verification (`:integration`)**: `ComposeOidcStubSupport` and `compose.oidc-stub.yaml` provision an inline Compose `configs[].content` YAML file (`tayt.public-base-url: http://haproxy:8080`, `tayt.auth.google.client-id`, `tayt.auth.google.issuer-uri: http://oidc-stub:9000`) mounted at `/etc/tayt/tayt.yaml` and a Compose `secrets[].environment` secret mounted at `/run/secrets/tayt/tayt.auth.google.client-secret` (both `uid: "10001"`, `gid: "10001"`, `mode: 0400`), verifying both external YAML and `configtree` secret resolution across the live Compose stack.

## Risks / Trade-offs

- **[Docker bind-mount directory pitfall if a missing host file is mounted in `compose.yaml`]** -> Do not declare a default host-file bind mount in base `compose.yaml`; rely on `optional:file:${TAYT_CONFIG_FILE:/etc/tayt/tayt.yaml}` and `optional:configtree:${TAYT_SECRETS_DIR:/run/secrets/tayt}/` inside `:server` (failing closed when `TAYT_CONFIG_FILE` or `TAYT_SECRETS_DIR` is explicitly set to a missing path), document `configs:`/`secrets:` mounts in `README.md`, and test real `0400` mounts in `compose.oidc-stub.yaml`.
- **[Sub-second `tayt.database.query-timeout` `Duration` values (e.g., `500ms`) silently truncating to `0` seconds in JDBC `Statement#setQueryTimeout(int)`]** -> Validate in `DatabaseProperties` -> `DatabaseConnectionSettings` projection that `queryTimeout` is at least `1s` and an exact or ceiling-safe positive integer number of seconds within bounds, failing fast at startup on `< 1s` or overflow values.
- **[Multiple `@ConfigurationProperties("tayt")` classes failing if `ignoreUnknownFields = false` were set on the root prefix]** -> Set `ignoreUnknownFields = false` on leaf `@ConfigurationProperties` records (`DatabaseProperties`, `HealthProperties`, `GoogleOidcProperties`) while keeping `:api`'s root `@ConfigurationProperties("tayt")` `ApiProperties` at default `ignoreUnknownFields = true` (covered by integration startup tests loading all three modules together).
- **[Accidental regression back to `@Value` or `@ConfigurationPropertiesScan` in future changes]** -> Add explicit ArchUnit rules in `ArchitectureIntegrationTest` failing `./gradlew :integration:check` if any production class depends on or is meta-annotated with `org.springframework.beans.factory.annotation.Value` or `org.springframework.boot.context.properties.ConfigurationPropertiesScan`.

## Migration Plan

1. **Pre-beta clean cutover**: Delete `server/src/main/resources/application.properties` and add `server/src/main/resources/application.yaml` in the same change alongside `:api`, `:database`, and `:server` `@ConfigurationProperties` `record`s.
2. **Compose & test updates**: Update `compose.yaml`, `ComposeOidcStubSupport`, `compose.oidc-stub.yaml`, unit/slice tests specifying test properties (`tayt.public-base-url` and `Duration` `tayt.database.*` keys), and `README.md`.
3. **Rollback**: Because zero PostgreSQL Flyway schema migrations or persistent data formats change, rolling back is a single `git revert` restoring `application.properties` and `@Value` bindings.

## Open Questions

- No in-force ADRs (`ADR-0001` through `ADR-0009` and `ADR-0011` through `ADR-0015`) require supersession or modification.
- One new additive repository ADR (`ADR-0016`) should record layered Spring Boot YAML + `configtree` external configuration and module-scoped `@EnableConfigurationProperties` Java 25 `record` binding (forbidding `@Value` and `@ConfigurationPropertiesScan`) so all upcoming domain slices (**Studio** registration, **Events**, messaging, media) follow the same pattern.

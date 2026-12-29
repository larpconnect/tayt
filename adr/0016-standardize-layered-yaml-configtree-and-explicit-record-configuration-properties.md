---
status: "accepted"
date: 2026-12-28
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/business.md, glossary/technical.md), ADR-0001 through ADR-0006, ADR-0012, ADR-0015, and adopt-yaml-configuration change
informed: All Tayt contributors and agents
---

# ADR-0016: Standardize Runtime Configuration on Layered Spring Boot YAML, `configtree` Secret Mounts, and Module-Scoped `@EnableConfigurationProperties` Java 25 Records

## Context and Problem Statement

Prior to `adopt-yaml-configuration`, **Tayt** (**Skein**) wired runtime configuration through `server/src/main/resources/application.properties` using twenty-plus explicit `${TAYT_...}` environment-variable bridges, multi-parameter `@Value` factory methods (`DatabaseModuleConfiguration#databaseConnectionSettings`, `ServerApplication#googleOidcSettings`, `ApiModuleConfiguration#authHttpSettings`), mixed raw integer timeout suffixes (`-ms`, `-seconds`) alongside ISO-8601 `Duration` strings, bespoke `TAYT_OTEL_*` and `TAYT_PUBLIC_BASE_URL` alias names that bypassed Spring Boot's relaxed binding, and eleven passthrough environment variables on the `server` service in `compose.yaml`.

As **Tayt** prepares to introduce hierarchical instance settings—starting with four-mode **Studio** registration (`ADMIN_ONLY`, `INVITE_ONLY`, `ADMIN_APPROVAL`, `SELF_SERVE`), per-**User** creation limits, and bootstrap operator definitions—continuing with flat `.properties` bridges and `@Value` parameter lists creates unsustainable environment-variable sprawl while risking accidental exposure of secrets in container environment metadata or broken standalone slice tests (`ADR-0003`). At the same time, `ADR-0005` requires the Spring-free `:migration` CLI to execute DDL migrations and scrub `TAYT_DATABASE_MIGRATION_*` credentials before `:server` launches so `:server` never holds DDL credentials at runtime.

How should **Tayt** structure, layer, and bind runtime application configuration and secrets across `:server`, Spring-wired library modules (`:api`, `:database`, and future domain adapters), and Docker deployments?

## Decision Drivers

- Replace flat environment-variable proliferation with a single structured, human-readable configuration file format supported natively by Spring Boot `4.2` without adding unmaintained or out-of-ecosystem third-party parsers (`AGENTS.md`, `ADR-0002`).
- Support file-backed container secrets (`/run/secrets/tayt/*`, isolating Tayt secrets from Kubernetes `/run/secrets/kubernetes.io/serviceaccount` and shared platform mounts) out of the box alongside automatic Spring Boot relaxed-binding `TAYT_*` environment and `--tayt.*` CLI overrides without writing `${TAYT_...}` bridges in packaged defaults.
- Preserve `ADR-0003`'s explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** isolation and standalone module slice testability (forbidding `@ConfigurationPropertiesScan` and eliminating `@Value` parameter soup).
- Preserve `ADR-0005` and `ADR-0006` least-privilege database credential separation so `:migration` remains Spring-free and `:server` config files never contain DDL-capable `tayt` migration or PostgreSQL superuser credentials.
- Enforce compile-time **Null-Marked** immutability, uniform `java.time.Duration` timeout semantics, fail-fast startup validation, and `[REDACTED]` secret formatting across all settings objects.

## Considered Options

- Replace `application.properties` with layered Spring Boot `4.2` YAML (`classpath:application.yaml` importing `optional:file:${TAYT_CONFIG_FILE:/etc/tayt/tayt.yaml}` and `optional:configtree:${TAYT_SECRETS_DIR:/run/secrets/tayt}/` with zero `${TAYT_...}` bridges), normalize `tayt.*` keys (`tayt.public-base-url` and `Duration`-typed timeouts), bind module-scoped `@NullMarked` `@ConfigurationProperties` Java 25 `record`s via explicit `@EnableConfigurationProperties` projecting into Spring-free `@Immutable` `*Settings` `record`s, forbid `@Value` and `@ConfigurationPropertiesScan` in production code via ArchUnit, and keep `:migration` Spring-free (`ADR-0005`).
- Adopt Lightbend/Typesafe Config HOCON (`com.typesafe:config`, `tayt.conf`) shared across `:migration` and `:server` via a custom Spring Boot `PropertySourceLoader`.
- Adopt TOML (`tools.jackson.dataformat:jackson-dataformat-toml`, `tayt.toml`) via a custom Spring Boot `PropertySourceLoader`.
- Centralize all `@ConfigurationProperties("tayt")` binding inside `:server` (`ServerApplication`) while removing configuration `@Bean` factories from library **Module Configuration** classes, or retain `application.properties` with `@Value` injection.

## Decision Outcome

Chosen option: "Replace `application.properties` with layered Spring Boot `4.2` YAML (`classpath:application.yaml` importing `optional:file:${TAYT_CONFIG_FILE:/etc/tayt/tayt.yaml}` and `optional:configtree:${TAYT_SECRETS_DIR:/run/secrets/tayt}/` with zero `${TAYT_...}` bridges), normalize `tayt.*` keys (`tayt.public-base-url` and `Duration`-typed timeouts), bind module-scoped `@NullMarked` `@ConfigurationProperties` Java 25 `record`s via explicit `@EnableConfigurationProperties` projecting into Spring-free `@Immutable` `*Settings` `record`s, forbid `@Value` and `@ConfigurationPropertiesScan` in production code via ArchUnit, and keep `:migration` Spring-free (`ADR-0005`)", because it uses Spring Boot `4.2`'s built-in SnakeYAML, `configtree`, and constructor-bound Java `record` `Binder` with zero new dependencies, eliminates manual env-var bridges while retaining automatic `TAYT_*` relaxed binding, preserves standalone `:api` and `:database` slice tests, and maintains strict DDL credential isolation.

- **Layered YAML & `configtree` Precedence (`:server`)**:
  - `server/src/main/resources/application.yaml` defines clean hierarchical defaults with zero `${TAYT_...}` bridges and imports `optional:file:${TAYT_CONFIG_FILE:/etc/tayt/tayt.yaml}` followed by `optional:configtree:${TAYT_SECRETS_DIR:/run/secrets/tayt}/`. When `TAYT_CONFIG_FILE` or `TAYT_SECRETS_DIR` is explicitly set, `:server` fails closed at startup if the configured path is missing or unreadable; absent default paths remain optional.
  - Effective precedence (lowest to highest) is: `classpath:application.yaml` -> external YAML file (`/etc/tayt/tayt.yaml`) -> `configtree` secret files (`/run/secrets/tayt/<property.path>`) -> Spring Boot relaxed-binding environment variables (`TAYT_*`) and CLI arguments (`--tayt.*`).
- **Normalized Property Namespace & Uniform `Duration` Timeouts**:
  - Application properties live under `tayt.*` (`tayt.public-base-url`, `tayt.health.*`, `tayt.database.*`, `tayt.auth.*`, `tayt.profile.*`, and upcoming domain subtrees such as `tayt.studios.*`), while Spring Actuator / OpenTelemetry settings use standard `management.*` keys (`ADR-0012`) without custom `TAYT_OTEL_*` aliases.
  - Timeout, TTL, and interval properties bound into `@ConfigurationProperties` use `java.time.Duration` (accepting human-readable `2s`, `5m`, `24h` or ISO-8601 `PT2S` literals), using raw numeric suffixes only for non-duration sentinels such as HikariCP's negative `tayt.database.hikari.initialization-fail-timeout-ms: -1`, while `@Scheduled` string attributes (`tayt.auth.cleanup.{interval,initial-delay}`) retain ISO-8601 `PT...` literals expected by Spring's scheduling parser.
- **Module-Scoped `@EnableConfigurationProperties` Records -> Spring-Free `*Settings` Records (`ADR-0003`)**:
  - Each Spring-wired module (`:api`, `:database`, `:server`, and future adapter modules) declares `@NullMarked` immutable Java 25 `@ConfigurationProperties` `record`s (using `@DefaultValue` constructor binding and `ignoreUnknownFields = false` on leaf subtrees) and registers them explicitly via `@EnableConfigurationProperties(...)` on its `@Configuration(proxyBeanMethods = false)` **Module Configuration** or **Module Composition Root**.
  - `@ConfigurationProperties` records project via pure factory/mapping methods into Spring-annotation-free `@Immutable` `*Settings` `record`s (`AuthHttpSettings`, `DatabaseConnectionSettings`, `GoogleOidcSettings`) that enforce domain/security invariants at startup and redact secrets as `[REDACTED]` in `toString()`.
  - `@Value` and `@ConfigurationPropertiesScan` are forbidden across all production classes by ArchUnit; compile-time annotation string attributes (`@ConcurrencyLimit(limitString = "...")`, `@Scheduled(... = "...")`) remain the sole consumer of `${tayt....}` property expressions.
- **DDL Migration Isolation & Compose Discipline (`ADR-0005`, `ADR-0006`)**:
  - `:migration` remains Spring-free and reads `TAYT_DATABASE_URL` and `TAYT_DATABASE_MIGRATION_*` from the pre-launch environment before `docker/server/entrypoint.sh` unsets them; `/etc/tayt/tayt.yaml` and `:server` bind zero migration or superuser credentials and `:server` fails closed at startup if any migration/superuser property key is present in Spring's `Environment`.
  - `compose.yaml` restricts `server.environment` to `TAYT_DATABASE_URL` and the fail-closed database role passwords (`TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, `TAYT_DATABASE_USER_PASSWORD`), avoiding default bind mounts to nonexistent host files while allowing deployment/test overrides to mount `/etc/tayt/tayt.yaml` and `/run/secrets/tayt/` owned by the server image's pinned `10001:10001` UID/GID with `0400` permissions.

### Consequences

- Good, because operators configure non-secret settings (**Studio** registration modes, quotas, OIDC client IDs/issuers, public base URL, timeouts) in a single structured `/etc/tayt/tayt.yaml` file and mount secrets via `/run/secrets/tayt/*` without growing `compose.yaml` `environment:` lists or ingesting platform mounts like Kubernetes service-account tokens.
- Good, because eliminating `@Value` parameter lists keeps bean factory methods concise, **Null-Marked**, and compliant with `50`-SLOC and **IOSP-Lite** / **Pure Factory Isolation** gates as configuration grows.
- Good, because standalone `@WebMvcTest` and module tests in `:api` and `:database` continue loading `ApiModuleConfiguration` or `DatabaseModuleConfiguration` independently without `:server`.
- Bad, because each Spring-wired module maintains a thin `@ConfigurationProperties` binding `record` alongside its Spring-free validated `*Settings` `record`.
- Bad, because pre-beta property paths (`tayt.public-base-url`, `tayt.database.hikari.connection-timeout`, `tayt.database.query-timeout`) and removal of `TAYT_OTEL_*` aliases are breaking changes for any local scripts using the retired names.

### Confirmation

- ArchUnit tests in `:integration` (`ArchitectureIntegrationTest`) verify that zero production classes declare, depend on, or are meta-annotated with `@Value` or `@ConfigurationPropertiesScan`, while preserving `:migration` independence from `org.springframework..` and library **Module Configuration** rules (`ADR-0003`).
- Layer 1 unit and slice tests in `:api`, `:database`, and `:server` verify default YAML binding, external YAML + `configtree` + relaxed-env precedence, standalone module slice binding, fail-fast validation on invalid durations/URLs/pool sizes/unknown leaf keys/forbidden migration keys/explicit missing external paths, and `[REDACTED]` `toString()` output at `>= 85%` line and `>= 90%` branch coverage.
- Cucumber + Testcontainers Compose scenarios in `:integration` verify both default `compose.yaml` startup without external YAML files and end-to-end Google OIDC login with `/etc/tayt/tayt.yaml` and `/run/secrets/tayt/tayt.auth.google.client-secret` mounted `0400` into `server`.

## Pros and Cons of the Options

### Layered Spring Boot YAML + `configtree` + module-scoped `@EnableConfigurationProperties` Java 25 `record`s

Use Spring Boot `4.2`'s built-in `application.yaml`, `optional:file:/etc/tayt/tayt.yaml`, `optional:configtree:/run/secrets/tayt/`, and explicit per-module `@EnableConfigurationProperties` `record`s projecting into validated `*Settings` `record`s.

- Good, because it requires zero third-party libraries beyond Spring Boot's existing runtime dependencies (`AGENTS.md`, `ADR-0002`).
- Good, because it supports Docker/Kubernetes file-mounted secrets natively via `configtree:` while retaining automatic `TAYT_*` relaxed environment overrides for free.
- Bad, because YAML indentation requires care in operator-authored `/etc/tayt/tayt.yaml` files.

### Lightbend / Typesafe Config HOCON (`com.typesafe:config`) via custom `PropertySourceLoader`

Parse `tayt.conf` HOCON files in `:common` / `:server` (and optionally `:migration`) and bridge them into Spring's `Environment`.

- Good, because HOCON supports comments, `include`, and braces without YAML indentation sensitivity, and works without Spring.
- Bad, because `com.typesafe:config` is largely maintenance-only upstream with a legacy Java 8 API lacking JSpecify nullability annotations, and sits outside `AGENTS.md`'s ordered Spring/Jackson library preferences.

### Jackson TOML (`jackson-dataformat-toml`) via custom `PropertySourceLoader`

Add `tools.jackson.dataformat:jackson-dataformat-toml` and register a custom Spring Boot `PropertySourceLoader` for `.toml` files.

- Good, because TOML avoids indentation sensitivity and uses Jackson 3 from the **Tayt** ecosystem.
- Bad, because Spring Boot does not ship a built-in TOML `ConfigDataLoader`, requiring custom loader maintenance and extra dependencies for capabilities YAML + `configtree` already provide natively.

### Single `:server`-only root `@ConfigurationProperties("tayt")` or continued `application.properties` + `@Value`

Either bind all `tayt.*` properties exclusively in `:server` or keep flat `.properties` files with `@Value` parameters.

- Good, because `:server`-only binding avoids per-module `@ConfigurationProperties` classes.
- Bad, because `:server`-only binding breaks standalone `:api` and `:database` module slice tests (`ADR-0003`), while keeping `@Value` + `${TAYT_...}` bridges perpetuates parameter bloat and environment-variable sprawl.

## More Information

- Related ADRs: `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md`, `adr/0002-centralize-versions-in-catalog-and-platforms.md`, `adr/0003-explicit-spring-module-configuration.md`, `adr/0005-standalone-spring-free-flyway-migration-cli.md`, `adr/0006-three-tier-postgresql-role-and-schema-isolation.md`, `adr/0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md`, `adr/0015-adopt-spring-security-filter-chain-spa-csrf-and-hashed-admin-storage-spis.md`
- Related change: `openspec/changes/adopt-yaml-configuration/design.md`
- Related specs: `openspec/changes/adopt-yaml-configuration/specs/application-configuration/spec.md`, `openspec/changes/adopt-yaml-configuration/specs/serving-infrastructure/spec.md`
- Revisit trigger: When dynamic admin-mutable instance settings stored in PostgreSQL `tayt_admin` tables are introduced alongside static startup YAML settings, or if multi-replica secret rotation requires live reload without container rolling restarts.

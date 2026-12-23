---
status: "accepted"
date: 2026-12-23
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/technical.md), ADR-0001 through ADR-0003, and add-flyway-and-database-roles change
informed: All Tayt contributors and agents
---

# ADR-0005: Execute Flyway Schema Migrations via a Standalone Spring-Free `:migration` CLI Prior to Launching `:server`

## Context and Problem Statement

**Tayt** requires repeatable, versioned PostgreSQL schema evolution across local Docker Compose and future multi-instance deployments while enforcing strict least-privilege database credentials (`tayt` for DDL vs. `tayt_admin` and `tayt_user` for runtime `:server` operations). Running Flyway automatically inside the `:server` Spring Boot process would require `:server` to retain DDL-capable `tayt` credentials for its entire runtime lifetime, whereas building `:migration` as a second Spring Boot application would boot two full Spring `ApplicationContext` instances sequentially on every container start and trigger `ADR-0003`'s multi-composition-root revisit condition.

How should **Tayt** package and execute Flyway database migrations relative to `:server`?

## Decision Drivers

- Enforce least-privilege runtime execution so the long-lived `:server` JVM never runs with DDL-capable `tayt` credentials in its process environment.
- Minimize pre-launch JVM startup latency when migrations run sequentially inside the application container entrypoint before `:server` starts.
- Keep `:server` as the sole Spring **Module Composition Root** (`ADR-0003`) and keep Flyway JARs and SQL DDL files off `:server`'s runtime classpath.
- Preserve full `tayt-application` (`ADR-0001`, `ADR-0002`) static analysis, **Null-Marked**, **IOSP-Lite**, **Pure Factory Isolation**, and JaCoCo coverage gates on migration code while keeping `:migration` reusable as an isolated pre-deploy job in future HA deployments.

## Considered Options

- Dedicated Spring-free `:migration` (`org.larpconnect.tayt.migration`) Java 25 CLI invoking Flyway directly, bundled alongside `:server` in `docker/server/Dockerfile` and run by the container entrypoint before scrubbing `TAYT_DATABASE_MIGRATION_*` variables and `exec`-ing `:server` as PID 1.
- Dedicated non-web Spring Boot `:migration` CLI application using `spring-boot-starter-flyway`.
- Separate one-shot `migration` container service in `compose.yaml` (`depends_on: service_completed_successfully`).
- In-process Flyway auto-migration inside `:server` during Spring Boot startup.

## Decision Outcome

Chosen option: "Dedicated Spring-free `:migration` (`org.larpconnect.tayt.migration`) Java 25 CLI invoking Flyway directly, bundled alongside `:server` in `docker/server/Dockerfile` and run by the container entrypoint before scrubbing `TAYT_DATABASE_MIGRATION_*` variables and `exec`-ing `:server` as PID 1", because it isolates DDL execution and migration SQL files into a fast, standalone Java 25 executable, keeps `:server` as the sole Spring **Module Composition Root**, aborts container startup cleanly if any migration fails, and scrubs migration credentials from PID 1's environment before `:server` launches.

- `:migration` applies `tayt-application`, owns `org.larpconnect.tayt.migration` (**Package-to-Module Parity**), depends only on `:parent`, `:common`, BOM-managed `flyway-core`, `flyway-database-postgresql`, `postgresql`, `logback-classic`, and `jspecify`, and has zero dependency on `org.springframework..`, `:api`, `:database`, or `:server`.
- Versioned SQL migrations reside in `migration/src/main/resources/db/migration/` and record history in `tayt.flyway_schema_history`.
- `docker/server/Dockerfile` packages `/opt/tayt/migration` and `/opt/tayt/server` with `/opt/tayt/entrypoint.sh`, which runs `/opt/tayt/migration/bin/migration` synchronously, fails closed on any non-zero exit code, runs `unset TAYT_DATABASE_MIGRATION_PASSWORD TAYT_DATABASE_MIGRATION_USERNAME TAYT_DATABASE_MIGRATION_CONNECT_RETRIES TAYT_DATABASE_MIGRATION_CONNECT_RETRY_INTERVAL_SECONDS`, and executes `exec /opt/tayt/server/bin/server "$@"` so `:server` becomes PID 1 without DDL credentials in `/proc/1/environ`.

### Consequences

- Good, because `:server` never depends on Flyway, never carries DDL SQL scripts on its classpath, and runs as PID 1 with `TAYT_DATABASE_MIGRATION_PASSWORD` scrubbed from its process environment.
- Good, because avoiding Spring Boot inside `:migration` keeps pre-launch migration execution fast and preserves `ADR-0003` (`:server` remains the sole Spring **Module Composition Root**).
- Good, because packaging `:migration` as an independent Gradle application distribution allows future HA production deployments to execute `/opt/tayt/migration/bin/migration` as an isolated pre-deploy job without refactoring Java modules.
- Bad, because in the single-container `compose.yaml` topology, container-level inspection metadata (`docker inspect`) still reflects environment variables passed to the `server` service even after `unset` removes them from PID 1's live process environment.
- Bad, because container startup launches a short-lived migration JVM process prior to `exec`-ing the `:server` JVM.

### Confirmation

- ArchUnit tests in `:integration` verify that `org.larpconnect.tayt.migration..` has zero dependencies on `org.springframework..`, `:api`, `:database`, or `:server`.
- Unit tests in `:migration` verify fail-closed exit when `TAYT_DATABASE_MIGRATION_PASSWORD` is missing/blank and Flyway execution behavior at `>= 85%` line and `>= 90%` branch coverage.
- Cucumber + Testcontainers Compose scenarios in `:integration` verify pre-launch migration completion, `200` `{"status": "UP"}` readiness, and absence of `TAYT_DATABASE_MIGRATION_PASSWORD` from `:server`'s PID 1 environment.

## Pros and Cons of the Options

### Dedicated Spring-free `:migration` CLI run in `docker/server` entrypoint with credential scrubbing

Standalone Java 25 Flyway CLI executed by `/opt/tayt/entrypoint.sh` prior to `unset` and `exec` of `:server`.

- Good, because it honors the single-application-container deployment workflow while keeping `:migration` cleanly modularized (`DESIGN.md`) and Spring-free.
- Good, because `exec` preserves direct POSIX signal delivery (`SIGTERM`) to `:server` as PID 1.
- Neutral, because `:migration` configures Flyway programmatically in ~30 lines of **IOSP-Lite** Java rather than via `application.properties`.
- Bad, because `docker inspect` on the Compose `server` container still lists initial container environment bindings unless external secret files or a separate job runner are used.

### Dedicated non-web Spring Boot `:migration` CLI (`spring-boot-starter-flyway`)

Build `:migration` as a second `@SpringBootApplication` with `WebApplicationType.NONE`.

- Good, because Flyway properties bind via Spring Boot `application.properties`.
- Bad, because booting a full Spring Boot context strictly to run `Flyway.migrate()` adds unnecessary pre-launch startup latency and introduces a second Spring composition root (`ADR-0003`).

### Separate one-shot `migration` container in `compose.yaml`

Run `:migration` in a separate `docker/migration/Dockerfile` service with `depends_on: service_completed_successfully`.

- Good, because `TAYT_DATABASE_MIGRATION_PASSWORD` is never passed to the `server` container definition in `compose.yaml`.
- Bad, because standalone `docker run` invocations of the `server` image no longer self-migrate before launching `:server`, adding an extra container image to build and orchestrate in local/single-node setups.

### In-process Flyway inside `:server`

Include `spring-boot-starter-flyway` directly in `:server` / `:database`.

- Good, because only one JVM launches during container startup.
- Bad, because `:server` must retain DDL-capable credentials or a third permanent DDL datasource in production, violating least-privilege separation between migration DDL and runtime traffic.

## More Information

- Related change: `openspec/changes/add-flyway-and-database-roles/design.md`
- Related spec: `openspec/changes/add-flyway-and-database-roles/specs/database-migrations/spec.md`
- Revisit trigger: When multi-replica HA production deployment templates are introduced and `:migration` is scheduled as an out-of-band release job rather than inside every replica's entrypoint, or if complex Java data backfills ever require sharing domain libraries with `:migration`.

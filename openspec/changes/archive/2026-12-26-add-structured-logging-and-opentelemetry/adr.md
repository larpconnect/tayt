# ADR Review Manifest

- Status: completed
- Review date: 2026-12-26

## Review Summary

ADR review completed for `add-structured-logging-and-opentelemetry`. All eleven previously in-force repository-level ADRs (`ADR-0001` through `ADR-0011`, prior highest sequence number `0011`) were reviewed and remain in force without supersession. One new durable architectural commitment governing dual-classpath Logback separation (`:test` plain-text `logback-test.xml` vs. `:server` Elastic Common Schema `ecs` JSON `StructuredLogEncoder`), quiet-by-default in-process Spring Boot `4.2` OpenTelemetry instrumentation (`spring-boot-starter-opentelemetry`), and OTel-free SLF4J MDC `X-Trace-Id` **Correlation ID** propagation in `:api` was drafted in MADR full style (`ADR-0012`), reviewed and confirmed by `dclements`, and marked `accepted`.

## In-Force ADRs Reviewed

- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`) - Shared build conventions and formatting, static-analysis, and JaCoCo coverage gates in `build-logic` (`tayt-common`, `tayt-library`, `tayt-application`, `tayt-platform`).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`) - Centralized external versions in `gradle/libs.versions.toml` paired with `:parent` and `:bom` **Java Platform**s.
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`) - Explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** per library module assembled exclusively at `:server`'s **Module Composition Root** and enforced via ArchUnit.
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`) - Canonical OpenAPI `3.1` JSON contracts (`openapi.json`) backed by native `@NullMarked` Java 25 `record` DTOs, Spring MVC route-parity verification, and JSON Schema `2020-12` wire validation.
- `adr/0005-standalone-spring-free-flyway-migration-cli.md` (`accepted`) - Execute Flyway schema migrations via a standalone Spring-free `:migration` Java 25 CLI run in `docker/server/entrypoint.sh` prior to scrubbing `TAYT_DATABASE_MIGRATION_*` variables and `exec`-ing `:server` as PID 1.
- `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` (`accepted`) - Enforce three-tier PostgreSQL `NOSUPERUSER` role and schema isolation (`tayt`, `tayt_admin`, `tayt_user`) with dual lazy Hikari pools in `:database`.
- `adr/0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md` (`accepted`) - Govern `:frontend` via `tayt-frontend` **Convention Plugin** with auto-provisioned Node 26 LTS, Spotless Biome formatting, `openapi-typescript` contract drift verification against `:api`'s `openapi.json`, and Vitest coverage gates.
- `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md` (`accepted`) - Serve the compiled frontend bundle from a read-only, unprivileged Caddy **Static Web Tier** container (`frontend`) behind HAProxy **Front Door Proxy** split routing and synthetic offline `500` JSON fallbacks.
- `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md` (`accepted`) - Partition 3NF–5NF **User** identity, email, **Profile**, OIDC binding, handshake, and session tables across RLS-enforced `tayt_user` and schema-isolated `tayt_admin`.
- `adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md` (`accepted`) - Authenticate browser sessions via explicit OpenAPI-governed `/api/auth/*` BFF Spring MVC controllers in `:api`, `RestClient` + `spring-security-oauth2-jose` in `:server`, and hashed database session cookies.
- `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md` (`accepted`) - Forbid sequential entity identifiers repository-wide; standardize on RFC 9562 UUIDv7 internal keys paired with dedicated UUIDv4 `public_id` columns for **Users** and **Studios**.

## New Durable ADRs Created

- `adr/0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md` (`accepted`) - Standardize on plain-text `logback-test.xml` + `api(libs.logback.classic)` in `:test` (with `verifyNoTestLogbackInRuntimeDist`), single-line Elastic Common Schema (`ecs`) JSON stdout logging via Spring Boot `4.2` `StructuredLogEncoder` (`structured-console-appender.xml`) in `:server`, quiet-by-default in-process `spring-boot-starter-opentelemetry` tracing (`trace-id-ratio` `1.0` sampling, `open-telemetry` observation conventions, W3C-only `consume`, baggage disabled, auto-configured `ContextPropagatingTaskDecorator`, isolated non-propagating external OIDC `RestClient`s, and all OTLP network exporters disabled by default), and OTel-free SLF4J MDC inline optional `X-Trace-Id` **Correlation ID** response headers referencing `#/components/schemas/TraceId` in `:api`.

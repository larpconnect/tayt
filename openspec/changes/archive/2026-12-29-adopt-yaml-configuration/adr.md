# ADR Review Manifest

- Status: completed
- Review date: 2026-12-28

## Review Summary

ADR review completed for `adopt-yaml-configuration`. All fifteen existing repository-level ADRs (`ADR-0001` through `ADR-0015`, prior highest sequence number `0015`) were reviewed, following `Supersedes` links (`ADR-0015` supersedes `ADR-0010`). All fourteen currently in-force ADRs (`ADR-0001` through `ADR-0009` and `ADR-0011` through `ADR-0015`, plus superseded historical `ADR-0010`) remain byte-identical without supersession, and one new additive durable architectural decision (`ADR-0016`) was drafted in MADR full style, reviewed and confirmed by `dclements`, and marked `"accepted"`.

## In-Force ADRs Reviewed

- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`) - Shared build conventions and formatting, static-analysis, and JaCoCo coverage gates in `build-logic` (`tayt-common`, `tayt-library`, `tayt-application`, `tayt-platform`).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`) - Centralized external versions in `gradle/libs.versions.toml` paired with `:parent` and `:bom` **Java Platforms**.
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`) - Explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** per library module assembled exclusively at `:server`'s **Module Composition Root** and enforced via ArchUnit.
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`) - Canonical OpenAPI `3.1` JSON contracts (`openapi.json`) backed by native `@NullMarked` Java 25 `record` DTOs, route-parity verification, and JSON Schema `2020-12` wire validation.
- `adr/0005-standalone-spring-free-flyway-migration-cli.md` (`accepted`) - Execute Flyway schema migrations via a standalone Spring-free `:migration` Java 25 CLI run in `docker/server/entrypoint.sh` prior to scrubbing `TAYT_DATABASE_MIGRATION_*` variables and `exec`-ing `:server` as PID 1.
- `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` (`accepted`) - Enforce three-tier PostgreSQL `NOSUPERUSER` role and schema isolation (`tayt`, `tayt_admin`, `tayt_user`) with opt-in per-table cross-schema `SELECT` grants and dual lazy Hikari pools in `:database`.
- `adr/0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md` (`accepted`) - Govern `:frontend` via `tayt-frontend` **Convention Plugin** with auto-provisioned Node 26 LTS, Spotless Biome formatting, `openapi-typescript` contract drift verification against `:api`'s `openapi.json`, and Vitest coverage gates.
- `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md` (`accepted`) - Serve the compiled frontend bundle from a read-only, unprivileged Caddy **Static Web Tier** container (`frontend`) behind HAProxy **Front Door Proxy** split routing.
- `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md` (`accepted`) - Partition 3NF–5NF **User** identity, email, **Profile**, OIDC binding, handshake, and session tables across RLS-enforced `tayt_user` and schema-isolated `tayt_admin`.
- `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md` (`accepted`) - Forbid sequential entity identifiers repository-wide; standardize on RFC 9562 UUIDv7 internal keys paired with dedicated UUIDv4 `public_id` columns for **Users** and **Studios**.
- `adr/0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md` (`accepted`) - Standardize on plain-text test Logback in `:test`, single-line ECS JSON stdout logging and quiet-by-default in-process OpenTelemetry correlation in `:server`, and `X-Trace-Id` **Correlation ID** response headers in `:api`.
- `adr/0013-adopt-google-aip-resource-oriented-http-json-conventions-under-api-v1.md` (`accepted`) - Adopt Google AIP resource-oriented HTTP/JSON conventions under `/api/v1` alongside RFC 9457 `ProblemDetail` errors, `/api/auth/*` BFF routes, and templated path matching in `:test`'s `OpenApiContractValidator`.
- `adr/0014-expose-read-only-admin-tables-to-userland-and-decompose-optional-profile-facts.md` (`accepted`) - Place platform-administered lifecycle (`tayt_admin.user_onboarding_completions`) and global curated reference (`tayt_admin.pronoun_presets`) tables in `tayt_admin` with explicit `GRANT SELECT ... TO tayt_user` and decompose optional **Profile** attributes as `1:0..1` `NOT NULL` projections in `tayt_user`.
- `adr/0015-adopt-spring-security-filter-chain-spa-csrf-and-hashed-admin-storage-spis.md` (`accepted, supersedes ADR-0010`) - Authenticate browser sessions via a Spring Security 7 `SecurityFilterChain`, `csrf.spa()` (`XSRF-TOKEN` / `X-XSRF-TOKEN`), `@AuthenticationPrincipal TaytAuthenticatedPrincipal`, and SHA-256-hashed `tayt_admin` storage SPIs.

## New Durable ADRs Created

- `adr/0016-standardize-layered-yaml-configtree-and-explicit-record-configuration-properties.md` (`accepted`) - Standardize `:server` runtime configuration on layered Spring Boot `4.2` YAML (`classpath:application.yaml` -> `optional:file:${TAYT_CONFIG_FILE:/etc/tayt/tayt.yaml}` -> `optional:configtree:${TAYT_SECRETS_DIR:/run/secrets}/` -> automatic relaxed-binding overrides with zero manual `${TAYT_...}` bridges), normalize `tayt.*` keys (`tayt.public-base-url` and `java.time.Duration` timeouts) and standard `management.*` keys, bind module-scoped `@NullMarked` `@ConfigurationProperties` Java 25 `record`s via explicit `@EnableConfigurationProperties` projecting into Spring-free `@Immutable` `*Settings` `record`s, forbid `@Value` and `@ConfigurationPropertiesScan` in production classes via ArchUnit, and preserve Spring-free `:migration` DDL credential isolation (`ADR-0005`).

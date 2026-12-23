# ADR Review Manifest

- Status: completed
- Review date: 2026-12-23

## Review Summary

ADR review completed for `add-flyway-and-database-roles`. All four previously in-force repository-level ADRs (`ADR-0001` through `ADR-0004`, prior highest sequence number `0004`) were reviewed and remain in force without supersession. Specifically, `ADR-0003`'s multi-composition-root revisit condition is not triggered because `:migration` is intentionally implemented as a Spring-free pure Java 25 CLI with zero dependency on Spring or `:database`, leaving `:server` as the sole Spring **Module Composition Root**. Two new durable architectural commitments introduced by this change were drafted, reviewed, and accepted as repository-level ADRs (`ADR-0005` and `ADR-0006`).

## In-Force ADRs Reviewed

- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`) - Shared build conventions and formatting, static-analysis, and JaCoCo coverage gates in `build-logic` (`tayt-common`, `tayt-library`, `tayt-application`, `tayt-platform`).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`) - Centralized external versions in `gradle/libs.versions.toml` paired with `:parent` and `:bom` **Java Platforms**.
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`) - Explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** per library module assembled exclusively at `:server`'s **Module Composition Root** and enforced via ArchUnit.
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`) - Canonical OpenAPI `3.1` JSON contracts (`openapi.json`) backed by native `@NullMarked` Java 25 `record` DTOs, Spring MVC route-parity verification, and JSON Schema 2020-12 wire validation.

## New Durable ADRs Created

- `adr/0005-standalone-spring-free-flyway-migration-cli.md` (`accepted`) - Execute Flyway schema migrations via a standalone Spring-free `:migration` Java 25 CLI run in the container entrypoint prior to scrubbing `TAYT_DATABASE_MIGRATION_*` variables and `exec`-ing `:server` as PID 1.
- `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` (`accepted`) - Enforce three-tier PostgreSQL `NOSUPERUSER` role and schema isolation (`tayt` DDL/schema owner, `tayt_admin` administration role, and `tayt_user` userland role) with opt-in per-table cross-schema read access and dual lazy Hikari pools (`@Primary` `tayt_user` and `@AdminDatabase` `tayt_admin`) in `:database`.

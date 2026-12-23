# ADR Review Manifest

- Status: completed
- Review date: 2026-12-23

## Review Summary

ADR review completed for `bootstrap-database-infrastructure`. All four currently in-force repository-level ADRs (`ADR-0001` through `ADR-0004`, highest sequence number `0004`) were reviewed and remain in force without supersession. Introducing `:database` (`org.larpconnect.tayt.database`) directly applies `ADR-0001` (`tayt-library` **Convention Plugin** quality gates), `ADR-0002` (centralized **Version Catalog** and `:parent` / `:bom` **Java Platforms**), `ADR-0003` (explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** in `DatabaseModuleConfiguration` imported solely by `:server`), and `ADR-0004` (preserving the closed OpenAPI `3.1` `GET /healthz` contract and dual drift guards). Slice-specific infrastructure choices (PostgreSQL `19.0-trixie` + PostGIS `3.7` container packaging, fail-closed `TAYT_DATABASE_PASSWORD` Compose wiring, and readiness-scoped `SELECT 1` probing) are governed by `specs/` and `design.md`, while durable persistence architecture decisions (schema migration tooling, ORM/query boundaries, and PostgreSQL Row-Level Security transaction runners) remain deferred to upcoming schema slices. Accordingly, no major new durable architectural decisions were introduced and no repository-level ADRs were created.

## In-Force ADRs Reviewed

- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`) - Shared build conventions and formatting, static-analysis, and JaCoCo coverage gates in `build-logic` (`tayt-common`, `tayt-library`, `tayt-application`, `tayt-platform`).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`) - Centralized external versions in `gradle/libs.versions.toml` paired with `:parent` and `:bom` **Java Platforms**.
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`) - Explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** per library module assembled exclusively at `:server`'s **Module Composition Root** and enforced via ArchUnit.
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`) - Canonical OpenAPI `3.1` JSON contracts (`openapi.json`) backed by native `@NullMarked` Java 25 `record` DTOs, Spring MVC route-parity verification, and JSON Schema 2020-12 wire validation.

## New Durable ADRs Created

- None - no major durable architectural decisions were introduced and no repository-level ADRs were created.

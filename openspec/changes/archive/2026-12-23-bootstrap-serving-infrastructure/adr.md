# ADR Review Manifest

- Status: completed
- Review date: 2026-12-22

## Review Summary

ADR review completed for `bootstrap-serving-infrastructure`. Two qualifying durable architectural decisions were drafted in MADR full style (`ADR-0003` and `ADR-0004`), reviewed and confirmed by `dclements`, and marked `accepted`. Neither prior in-force ADR (`ADR-0001`, `ADR-0002`) required supersession. Slice-local `500` healthcheck routing and HAProxy fallback rules remain governed by the change specs and `design.md` rather than a permanent ADR so they can evolve cleanly as broader infrastructure lands.

## In-Force ADRs Reviewed

- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`) - Shared build and static-analysis/coverage quality gates in `build-logic` (`tayt-common`, `tayt-library`, `tayt-application`, `tayt-platform`).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`) - Centralized dependency versions in `gradle/libs.versions.toml` with `:parent` and `:bom` **Java Platforms**.

## New Durable ADRs Created

- `adr/0003-explicit-spring-module-configuration.md` (`accepted`) - Wire Spring modules via explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** classes assembled exclusively at the `:server` **Module Composition Root** and enforced via ArchUnit.
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`) - Enforce spec-first OpenAPI `3.1` JSON contracts (`openapi.json`) via native `@NullMarked` Java 25 `record` DTOs and dual automated drift guards (Spring route-parity verification and JSON Schema 2020-12 wire validation).

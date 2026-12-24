# ADR Review Manifest

- Status: completed
- Review date: 2026-12-24

## Review Summary

ADR review completed for `bootstrap-frontend-infrastructure`. All six previously in-force repository-level ADRs (`ADR-0001` through `ADR-0006`, prior highest sequence number `0006`) were reviewed and remain in force without supersession. Specifically, `ADR-0001`'s new-archetype revisit trigger is satisfied without superseding `ADR-0001` because `tayt-common` already isolates Java-only plugins and quality gates inside `plugins.withType<JavaPlugin>`, allowing the new `tayt-frontend` **Convention Plugin** to compose `tayt-common` cleanly alongside `tayt-library`, `tayt-application`, and `tayt-platform`. Two new durable architectural commitments introduced by this change were drafted in MADR full style (`ADR-0007` and `ADR-0008`), reviewed and confirmed by `dclements`, and marked `accepted`.

## In-Force ADRs Reviewed

- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`) - Shared build conventions and formatting, static-analysis, and JaCoCo coverage gates in `build-logic` (`tayt-common`, `tayt-library`, `tayt-application`, `tayt-platform`).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`) - Centralized external versions in `gradle/libs.versions.toml` paired with `:parent` and `:bom` **Java Platforms**.
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`) - Explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** per library module assembled exclusively at `:server`'s **Module Composition Root** and enforced via ArchUnit.
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`) - Canonical OpenAPI `3.1` JSON contracts (`openapi.json`) backed by native `@NullMarked` Java 25 `record` DTOs, Spring MVC route-parity verification, and JSON Schema 2020-12 wire validation.
- `adr/0005-standalone-spring-free-flyway-migration-cli.md` (`accepted`) - Execute Flyway schema migrations via a standalone Spring-free `:migration` Java 25 CLI run in the container entrypoint prior to scrubbing `TAYT_DATABASE_MIGRATION_*` variables and `exec`-ing `:server` as PID 1.
- `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` (`accepted`) - Enforce three-tier PostgreSQL `NOSUPERUSER` role and schema isolation (`tayt` DDL/schema owner, `tayt_admin` administration role, and `tayt_user` userland role) with opt-in per-table cross-schema read access and dual lazy Hikari pools (`@Primary` `tayt_user` and `@AdminDatabase` `tayt_admin`) in `:database`.

## New Durable ADRs Created

- `adr/0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md` (`accepted`) - Govern the non-JVM `:frontend` module via a `tayt-frontend` **Convention Plugin** in `build-logic` composing `tayt-common` and auto-provisioned Node 26 LTS, Spotless Biome formatting, `openapi-typescript` contract drift verification against `:api`'s `openapi.json`, strict TypeScript + Biome lint checks, and Vitest `85%` line / `90%` branch coverage gates.
- `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md` (`accepted`) - Serve the compiled frontend bundle from a read-only, unprivileged Caddy **Static Web Tier** container (`frontend`) behind HAProxy **Front Door Proxy** split routing (scoping HTTP `500` `{"status":"DOWN"}` JSON fallback strictly to `/healthz` and `/api/*` while keeping web assets independently available), verified end-to-end via Testcontainers headless Chromium in `:integration`.

---
status: "accepted"
date: 2026-12-24
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/technical.md), ADR-0001, ADR-0002, ADR-0004, and bootstrap-frontend-infrastructure change
informed: All Tayt contributors and agents
---

# ADR-0007: Govern the Non-JVM `:frontend` Module via a `tayt-frontend` Convention Plugin with Auto-Provisioned Node LTS, Spotless Biome, OpenAPI TypeScript Drift Guards, and Vitest Coverage Gates

## Context and Problem Statement

**Tayt** is adding its TypeScript, SolidJS, Vite, and TailwindCSS v4 web frontend in `frontend/` (`:frontend`) to complete the end-to-end **Walking Skeleton**. Existing build conventions (`ADR-0001`) define `tayt-common`, `tayt-library`, `tayt-application`, and `tayt-platform` around Gradle's JVM and platform plugins, and explicitly flag adding a new non-JVM module archetype (such as a frontend module) as an ADR trigger. Without a dedicated frontend **Convention Plugin** integrated into Gradle, frontend formatting, linting, OpenAPI contract synchronization, unit test coverage, and Node.js toolchain versions would fall outside `./gradlew spotlessApply` and `./gradlew check build`, requiring separate manual setup in local development and `.github/workflows/ci.yml`.

How should `:frontend`'s Node.js toolchain, formatting, static verification, OpenAPI contract alignment, unit test coverage gates, and dependency locking be integrated into **Tayt**'s multi-module Gradle build?

## Decision Drivers

- Maintain `./gradlew spotlessApply`, `./gradlew check`, and `./gradlew check build` as the single authoritative verification and build entry point across both JVM and frontend modules without requiring preinstalled host Node.js runtimes.
- Reuse `tayt-common` (`ADR-0001`) for base metadata and Kotlin Gradle script formatting without activating `JavaPlugin` tasks or coupling non-JVM npm dependencies into `:parent` / `:bom` **Java Platforms** (`ADR-0002`).
- Enforce equivalent code-quality rigor on `:frontend` as on Java modules: unified Spotless formatting, strict static typechecking and linting, automated OpenAPI `3.1` contract drift detection (`ADR-0004`), and minimum `85%` line and `90%` branch unit test coverage.
- Centralize Gradle plugin and Spotless formatter tool versions in `gradle/libs.versions.toml` (**Version Catalog**) while locking npm dependency trees deterministically via `frontend/package-lock.json`.

## Considered Options

- Dedicated `tayt-frontend` **Convention Plugin** in `build-logic` composing `tayt-common` and `com.github.node-gradle.node` (auto-provisioning pinned Node 26 LTS), Spotless Biome formatting shared with `frontend/biome.json`, committed `openapi-typescript` schema definitions verified for zero drift against `:api`'s `openapi.json`, strict `tsc --noEmit` + Biome lint checks, and Vitest `85%` line / `90%` branch coverage verification.
- Separate npm/pnpm scripts invoked manually or from a separate GitHub Actions job outside Gradle and Spotless.
- Prettier + ESLint wired via custom `Exec` tasks without Spotless integration or `gradle-node-plugin` auto-provisioning.
- Coupling `:frontend` into `JavaPlugin` / WebJar packaging inside `:bom` and serving compiled assets from the `:server` JVM classpath.

## Decision Outcome

Chosen option: "Dedicated `tayt-frontend` **Convention Plugin** in `build-logic` composing `tayt-common` and `com.github.node-gradle.node` (auto-provisioning pinned Node 26 LTS), Spotless Biome formatting shared with `frontend/biome.json`, committed `openapi-typescript` schema definitions verified for zero drift against `:api`'s `openapi.json`, strict `tsc --noEmit` + Biome lint checks, and Vitest `85%` line / `90%` branch coverage verification", because it brings `:frontend` under the exact same single-command Gradle lifecycle, hermetic toolchain provisioning, Spotless workflow, contract drift protection, and coverage thresholds as every Java module while keeping JVM and npm dependency graphs cleanly separated.

- `tayt-frontend` applies `tayt-common` (inheriting group metadata, reproducible archive settings, and Spotless `kotlinGradle` formatting without triggering `plugins.withType<JavaPlugin>`) and `com.github.node-gradle.node` configured with `download = true` and a pinned Node.js 26 LTS version from `gradle/libs.versions.toml`.
- `tayt-frontend` configures Spotless Biome formatting (version pinned in `gradle/libs.versions.toml` and synchronized with `@biomejs/biome` in `frontend/package.json`) referencing `frontend/biome.json` so `./gradlew spotlessApply`, `./gradlew spotlessCheck`, and `biome lint` enforce one canonical rule set.
- `:frontend` generates TypeScript API types (`frontend/src/api/openapi-schema.d.ts`) from `api/src/main/resources/openapi/openapi.json` via `openapi-typescript` and runs a deterministic `verifyOpenApiTypes` drift check during `./gradlew :frontend:check` without adding a JVM project dependency or `:bom` **Java Platform** entry.
- `:frontend:check` executes `spotlessCheck`, `verifyOpenApiTypes`, strict TypeScript compilation (`tsc --noEmit`), `biome lint`, and `vitest run --coverage` (`@vitest/coverage-v8` enforcing `>= 85%` line and `>= 90%` branch coverage), while `:frontend:build` runs `vite build` to emit the static bundle under `frontend/build/dist`.

### Consequences

- Good, because developers and `.github/workflows/ci.yml` run `./gradlew spotlessApply` and `./gradlew check build` with zero separate Node installation steps, matching Foojay's JDK 25 auto-provisioning ergonomics.
- Good, because any breaking change to `api/src/main/resources/openapi/openapi.json` that is not reflected in `:frontend` fails `./gradlew check` automatically via `verifyOpenApiTypes` and `tsc --noEmit`.
- Good, because `:frontend` stays cleanly excluded from `:bom` and ArchUnit Java **Package-to-Module Parity** scans, avoiding dummy Java packages or WebJar coupling.
- Bad, because the Biome version is declared in both `gradle/libs.versions.toml` (for Spotless's standalone Biome runner) and `frontend/package.json` (for `biome lint`), requiring synchronized upgrades.
- Bad, because fresh uncached Gradle runs download the pinned Node.js distribution and run `npm ci` once before executing frontend tasks.

### Confirmation

- `build-logic/` defines `tayt-frontend.gradle.kts` applied by `:frontend`, while `ADR-0001` remains in force for `tayt-common`, `tayt-library`, `tayt-application`, and `tayt-platform`.
- `./gradlew spotlessCheck :frontend:check :frontend:build` succeeds on a host using Gradle-provisioned Node 26 LTS and fails on Biome formatting/lint errors, `openapi.json` TypeScript drift, `tsc` type errors, or Vitest coverage below `85%` lines / `90%` branches.
- `:bom` (`bom/build.gradle.kts`) constrains only internal Java modules and omits `:frontend`.

## Pros and Cons of the Options

### `tayt-frontend` **Convention Plugin** with auto-provisioned Node LTS, Spotless Biome, OpenAPI TS drift check, and Vitest gates

Integrate Node provisioning, Biome formatting/linting, `openapi-typescript` verification, `tsc`, Vitest `85%`/`90%` coverage, and Vite bundling into `build-logic`.

- Good, because one Gradle lifecycle governs formatting, verification, and building across the entire ten-module repository.
- Good, because Biome formats and lints TypeScript, TSX, CSS, and JSON with minimal dependency footprint and native Spotless `8.12+` support.
- Neutral, because npm transitive versions live in `frontend/package-lock.json` while Gradle plugin/tool versions live in `gradle/libs.versions.toml`.
- Bad, because `build-logic` gains one additional convention plugin and Node plugin dependency to maintain.

### Standalone npm scripts and separate CI job outside Gradle

Keep `frontend/` unmanaged by `settings.gradle.kts`, running `npm` manually and adding a separate Node job to `.github/workflows/ci.yml`.

- Good, because `build-logic` remains JVM-only.
- Bad, because `./gradlew check build` and `./gradlew spotlessApply` can pass locally while frontend formatting, OpenAPI TypeScript parity, or unit tests are broken.

### Prettier + ESLint via ad-hoc `Exec` tasks without Spotless or `gradle-node-plugin`

Shell out to ambient host `node`/`npx` for Prettier and ESLint in `frontend/build.gradle.kts`.

- Good, because it avoids adding `gradle-node-plugin` to `build-logic`.
- Bad, because builds become non-hermetic across different developer Node versions, `.github/workflows/ci.yml` fails without extra setup steps, and formatting bypasses Spotless.

### Package `:frontend` as a Java WebJar inside `:bom` and `:server`

Wrap compiled frontend assets inside a JAR consumed as a runtime dependency of `:server`.

- Good, because `:frontend` looks like a `java-library` module to Gradle.
- Bad, because it couples static web asset delivery to the `:server` JVM lifecycle and contradicts the dedicated **Static Web Tier** architecture (`DESIGN.md`).

## More Information

- Related ADRs: `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md`, `adr/0002-centralize-versions-in-catalog-and-platforms.md`, `adr/0004-spec-first-openapi-with-dual-drift-guards.md`
- Related change: `openspec/changes/bootstrap-frontend-infrastructure/design.md`
- Related specs: `openspec/changes/bootstrap-frontend-infrastructure/specs/gradle-build-conventions/spec.md`, `openspec/changes/bootstrap-frontend-infrastructure/specs/frontend-application/spec.md`
- Revisit trigger: When multiple frontend workspaces (such as shared design-system packages or AsyncAPI WebSocket codegen) require monorepo workspace orchestration across multiple non-JVM directories.

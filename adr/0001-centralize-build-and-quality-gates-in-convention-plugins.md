---
status: "accepted"
date: 2026-12-21
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md) and initialize-gradle-build-foundation change
informed: All Tayt contributors and agents
---

# ADR-0001: Centralize Build and Quality Gates in `build-logic` Convention Plugins

## Context and Problem Statement

**Tayt** is establishing its Gradle 9.9.4 and Java 25 LTS build foundation across multiple modules (`:parent`, `:bom`, `:test`, `:common`, `:server`, with additional modules planned in `DESIGN.md`). Without centralized build conventions, each module would duplicate group metadata, archive settings, script formatting, toolchain setup, preview flags, Spotless formatting, Checkstyle metric limits, ErrorProne/NullAway **Null-Marked** checks, SpotBugs configuration, JUnit 6 setup, and JaCoCo coverage thresholds.

How should shared build configuration and mandatory quality gates be packaged and applied across **Tayt** Gradle subprojects?

## Decision Drivers

- Enforce uniform group metadata, script formatting, Java 25 toolchain, static analysis, and coverage gates (85% line, 90% branch) on every module from the first commit.
- Keep Gradle configuration-cache and build-cache friendly without cross-project configuration coupling.
- Share common conventions through a dedicated `tayt-common` **Convention Plugin** applied by the three module-archetype **Convention Plugins** (`tayt-library`, `tayt-application`, `tayt-platform`).
- Prevent `buildSrc` invalidation cascades across unrelated edits and support type-safe Kotlin DSL authoring.

## Considered Options

- `build-logic` included build with a shared `tayt-common` **Convention Plugin** applied by `tayt-library`, `tayt-application`, and `tayt-platform`.
- `build-logic` included build with three **Convention Plugins** (`tayt-library`, `tayt-application`, `tayt-platform`) and an internal shared Kotlin helper function.
- Root `build.gradle.kts` `subprojects {}` / `allprojects {}` imperative configuration block.
- `buildSrc` directory with precompiled plugins.

## Decision Outcome

Chosen option: "`build-logic` included build with a shared `tayt-common` **Convention Plugin** applied by `tayt-library`, `tayt-application`, and `tayt-platform`", because it isolates build logic in a reusable included build, preserves configuration-cache cleanliness, shares cross-cutting settings explicitly via standard Gradle plugin composition, and keeps Java-only quality wiring cleanly scoped away from platform modules.

- `tayt-common` applies `base` and `com.diffplug.spotless` unconditionally across all modules (configuring `group = "org.larpconnect.tayt"`, reproducible archive defaults, and Spotless `kotlinGradle` formatting for `*.gradle.kts` scripts), and reactively configures the Java 25 toolchain (`JavaLanguageVersion.of(25)` with `--enable-preview`), Spotless `java` (`googleJavaFormat`), `net.ltgt.errorprone` + NullAway (JSpecify mode on `org.larpconnect.tayt`), `checkstyle`, `com.github.spotbugs`, JUnit 6 Platform, and `jacoco` (85% line / 90% branch) inside `plugins.withType<JavaPlugin> { ... }` so `tayt-platform` can share `tayt-common` without triggering a `JavaPlugin` conflict.
- `tayt-library` applies `tayt-common` and Gradle's `java-library` plugin.
- `tayt-application` applies `tayt-common` and Gradle's `application` plugin, and configures `--enable-preview` JVM arguments for runtime and distribution scripts.
- `tayt-platform` applies `tayt-common` and Gradle's `java-platform` plugin and enables `javaPlatform.allowDependencies()`.

### Consequences

- Good, because every module shares identical group metadata, reproducible archive settings, and Kotlin Gradle script formatting through `tayt-common`.
- Good, because every Java module inherits identical Java 25 toolchain resolution, Spotless (Google Java Format), Checkstyle metric limits (500 file SLOC, 50 method SLOC, 10 cyclomatic complexity, 200 NPath complexity, 100-char lines), ErrorProne + NullAway (JSpecify mode), SpotBugs, JUnit 6, and JaCoCo (85% line / 90% branch) gates with a single archetype plugin line.
- Good, because `build-logic` shares the root `gradle/libs.versions.toml` **Version Catalog** without requiring legacy `buildSrc` global classpath invalidation.
- Good, because `plugins.withType<JavaPlugin>` prevents `tayt-platform` from inheriting Java compilation or bytecode analysis tasks.
- Bad, because adding or modifying a plugin inside `build-logic` introduces a small included-build bootstrap step and requires familiarity with Gradle Kotlin DSL precompiled script plugins.
- Bad, because strict compile-time gates (ErrorProne/NullAway, SpotBugs, Checkstyle, JaCoCo) on Java 25 `--enable-preview` require verifying upstream tool compatibility on every JDK or tool upgrade.

### Confirmation

- `build-logic/` exposes `tayt-common`, `tayt-library`, `tayt-application`, and `tayt-platform`, with `tayt-library`, `tayt-application`, and `tayt-platform` each applying `tayt-common`.
- `:parent` and `:bom` apply `tayt-platform`; `:test` and `:common` apply `tayt-library`; `:server` applies `tayt-application`.
- `./gradlew check build` succeeds locally and in `.github/workflows/ci.yml`, executing `spotlessCheck` on Kotlin Gradle scripts and Java sources, `checkstyleMain`, `checkstyleTest`, compilation with ErrorProne and NullAway, `spotbugsMain`, `spotbugsTest`, `test`, and `jacocoTestCoverageVerification`.

## Pros and Cons of the Options

### `build-logic` included build with shared `tayt-common` and three archetype **Convention Plugins**

Precompiled Kotlin DSL plugins under `build-logic/` with `tayt-common` applied by `tayt-library`, `tayt-application`, and `tayt-platform`.

- Good, because it uses idiomatic Gradle plugin composition across all three module archetypes.
- Good, because it supports configuration caching, composite-build isolation, and clean modular plugin evolution.
- Good, because non-Java modules (such as `:parent` and `:bom`) share base metadata and script formatting via `tayt-common` without activating Java-only plugins.
- Neutral, because `build-logic/settings.gradle.kts` explicitly mounts `../gradle/libs.versions.toml`.
- Bad, because it adds a separate included build directory and settings file to maintain.

### `build-logic` included build with three **Convention Plugins** and internal helper

Precompiled Kotlin DSL plugins under `build-logic/` sharing Java quality setup through an internal Kotlin helper function instead of a `tayt-common` plugin.

- Good, because it keeps the public plugin surface strictly to three plugin IDs.
- Bad, because cross-cutting non-Java conventions (group, reproducible archives, Kotlin DSL formatting) cannot be composed cleanly as a shared **Convention Plugin** across `tayt-platform`, `tayt-library`, and `tayt-application`.

### Root `subprojects {}` configuration block

Imperatively configure all modules from the root `build.gradle.kts`.

- Good, because it keeps initial file count slightly lower.
- Bad, because it couples all subprojects to the root project, undermines Gradle project isolation and configuration-cache best practices, and becomes brittle as non-Java modules (such as frontend) are added.

### `buildSrc` directory

Place precompiled plugins inside `buildSrc/`.

- Good, because Gradle automatically puts `buildSrc` on the root buildscript classpath without `includeBuild`.
- Bad, because edits to `buildSrc` invalidate build caches more broadly and cannot cleanly compose like an independent included build.

## More Information

- Related change: `openspec/changes/initialize-gradle-build-foundation/design.md`
- Related spec: `openspec/changes/initialize-gradle-build-foundation/specs/gradle-build-conventions/spec.md`
- Revisit trigger: When a new distinct module archetype (such as a frontend or test-fixtures module) requires its own **Convention Plugin**.

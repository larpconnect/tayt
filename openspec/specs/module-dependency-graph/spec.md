# module-dependency-graph Specification

## Purpose
Defines the centralized **Version Catalog**, the `:parent` and `:bom` **Java Platform** modules, the acyclic multi-module dependency graph, and **Package-to-Module Parity** with `@NullMarked` package defaults across **Tayt** modules.

## Requirements

### Requirement: Centralized Version Catalog constrained to foundation dependencies
All third-party library and plugin versions used by the root build, subprojects, and `build-logic` MUST be declared exclusively in `gradle/libs.versions.toml`, and MUST be limited to dependencies required by the initial build foundation and specified modules.

#### Scenario: Build scripts resolve versions from the centralized catalog
- **GIVEN** `gradle/libs.versions.toml` declares the foundation plugin and library versions
- **WHEN** `build-logic` and subproject build scripts are evaluated
- **THEN** all external dependency coordinates and plugin versions resolve from the **Version Catalog** without hardcoded duplicate version strings

#### Scenario: Unrequested runtime libraries are omitted
- **GIVEN** the initial build foundation excludes functional features and deferred modules
- **WHEN** `gradle/libs.versions.toml` and module build scripts are inspected
- **THEN** no unrequested dependencies (such as database drivers, Spring Boot starters, message broker clients, or frontend toolchains) are declared

### Requirement: Platform version alignment via `:parent` and `:bom`
The `:parent` **Java Platform** SHALL declare only external dependency constraints and imported BOMs, and the `:bom` **Java Platform** SHALL import `:parent` and declare constraints for `:test`, `:common`, and `:server`.

#### Scenario: Inspecting `:parent` platform constraints
- **GIVEN** `:parent` applies `tayt-platform`
- **WHEN** its declared dependencies are evaluated
- **THEN** `:parent` contains only external BOM imports and dependency constraints and produces no compiled bytecode

#### Scenario: Inspecting `:bom` platform constraints
- **GIVEN** `:bom` applies `tayt-platform`
- **WHEN** its declared dependencies are evaluated
- **THEN** `:bom` declares `:parent` and constrains the internal modules `:test`, `:common`, and `:server`

### Requirement: Initial five-module dependency topology
The root `settings.gradle.kts` MUST include only the five initial modules `:parent`, `:bom`, `:test`, `:common`, and `:server` (plus `build-logic` as an included build), wired in a strictly acyclic dependency graph matching their declared scopes.

#### Scenario: Verifying `:test` and `:common` dependency scopes
- **GIVEN** `:test` and `:common` apply `tayt-library`
- **WHEN** their dependency configurations are inspected
- **THEN** `:test` exposes JUnit 6 and AssertJ as `api` dependencies, depends on `:parent`, and runs its own tests using `:test`; and `:common` exposes SLF4J and Guava as `api` dependencies, depends on `:parent`, and uses `:test` for unit tests

#### Scenario: Verifying `:server` dependency scopes and omitted modules
- **GIVEN** `:server` applies `tayt-application`
- **WHEN** the Gradle project graph is resolved
- **THEN** `:server` depends on `:common` and uses `:test` for unit tests, no circular project dependencies exist, and no other planned modules from `DESIGN.md` or `AGENTS.md` are registered

### Requirement: Package-to-Module Parity and tested bootstrap smoke stubs
Each Java module (`:test`, `:common`, `:server`) SHALL declare a single top-level package under `org.larpconnect.tayt.<module>` annotated with JSpecify `@NullMarked` in `package-info.java`, and any minimal non-functional bootstrap stub placed in a module MUST be covered by unit tests.

#### Scenario: Verifying package parity and nullability defaults
- **GIVEN** the source trees for `:test`, `:common`, and `:server`
- **WHEN** the Java packages are inspected
- **THEN** each module owns only `org.larpconnect.tayt.test`, `org.larpconnect.tayt.common`, or `org.larpconnect.tayt.server` respectively and defines `@NullMarked` in its main `package-info.java`

#### Scenario: Executing bootstrap smoke stubs and tests
- **GIVEN** each Java module contains only minimal non-functional bootstrap code and matching JUnit 6 tests
- **WHEN** `./gradlew test` and `:server:installDist` execute
- **THEN** all bootstrap unit tests pass, zero functional domain behavior is introduced, and `:server` packages cleanly with its declared main class

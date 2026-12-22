## Why

**Tayt** is currently a documentation- and specification-only repository with no executable build system, dependency governance, static analysis gates, or continuous integration pipeline. Establishing a reproducible Gradle 9.9.4 and Java 25 LTS build foundation now ensures every subsequent module and feature starts under uniform formatting, null-safety, static analysis, coverage, and CI verification from the first commit.

## What Changes

- Initialize a Gradle `9.9.4` wrapper (`gradlew`, `gradlew.bat`, and `gradle/wrapper/` with SHA-256 checksum verification) and root `settings.gradle.kts` configured with the `org.gradle.toolchains.foojay-resolver-convention` (`1.0.0`) plugin for automatic JDK 25 toolchain provisioning.
- Add a centralized `gradle/libs.versions.toml` **Version Catalog** declaring only the plugin and library versions required for this foundation.
- Create a `build-logic` included build exposing a shared `tayt-common` **Convention Plugin** applied by the three archetype **Convention Plugins**:
  - `tayt-common` (shared base conventions: `base`, `group = "org.larpconnect.tayt"`, reproducible archives, Spotless `kotlinGradle` formatting, and reactive `JavaPlugin` quality gates)
  - `tayt-library` (applying `tayt-common` and Gradle's `java-library` plugin)
  - `tayt-application` (applying `tayt-common` and Gradle's `application` plugin)
  - `tayt-platform` (applying `tayt-common` and Gradle's `java-platform` plugin)
  with shared Java quality enforcement via Spotless (Google Java Format), Checkstyle (repo metric limits), ErrorProne + NullAway (JSpecify **Null-Marked** mode), SpotBugs, and JaCoCo (85% line and 90% branch coverage minimums).
- Scaffold the initial five-module acyclic layout under the `org.larpconnect.tayt.<module>` namespace enforcing **Package-to-Module Parity**:
  - `:parent` (**Java Platform** declaring external BOMs and constraints only)
  - `:bom` (**Java Platform** importing `:parent` and constraining `:test`, `:common`, and `:server`)
  - `:test` (library exposing JUnit 6 and AssertJ as `api` dependencies, depending on `:parent`, and self-testing via `:test`)
  - `:common` (library exposing SLF4J and Guava as `api` dependencies, depending on `:parent`, and testing via `:test`)
  - `:server` (application depending on `:common` and testing via `:test`)
- Include minimal non-functional bootstrap/smoke stubs with full unit tests in `:test`, `:common`, and `:server` (alongside `@NullMarked` `package-info.java` descriptors) so CI exercises every compilation, linting, test, coverage, and application-packaging gate.
- Add a GitHub Actions CI workflow (`.github/workflows/ci.yml`) that runs build and verification checks on pushes and pull requests.
- Add a root `README.md` documenting prerequisites, module layout, and wrapper commands to build, verify, format, and run the project.
- Explicitly exclude functional domain code, additional modules deferred from `DESIGN.md` and `AGENTS.md`, and unrequested third-party dependencies.

## Capabilities

### New Capabilities
- `gradle-build-conventions`: Gradle 9.9.4 wrapper, Foojay Java 25 toolchain resolution, `build-logic` **Convention Plugins** (`tayt-common` shared across `tayt-library`, `tayt-application`, and `tayt-platform`), and mandatory static analysis, formatting, and JaCoCo coverage gates.
- `module-dependency-graph`: Centralized **Version Catalog** (`gradle/libs.versions.toml`) and initial five-module acyclic layout (`:parent`, `:bom`, `:test`, `:common`, `:server`) enforcing **Package-to-Module Parity** (`org.larpconnect.tayt.<module>`), JSpecify **Null-Marked** packages, and tested bootstrap smoke stubs.
- `build-ci-and-docs`: GitHub Actions CI pipeline executing build and verification checks on pushes and pull requests, plus developer build documentation in `README.md`.

### Modified Capabilities

None.

## Impact

- **Build & Tooling**: Adds `gradlew`, `gradlew.bat`, `gradle/wrapper/*`, `gradle/libs.versions.toml`, `gradle.properties`, `settings.gradle.kts`, `build.gradle.kts`, and `build-logic/`.
- **Quality Configuration**: Adds `config/checkstyle/checkstyle.xml` and `config/spotbugs/exclude.xml`.
- **Modules**: Adds `parent/`, `bom/`, `test/`, `common/`, and `server/` directories with minimal Kotlin DSL build scripts, `@NullMarked` `package-info.java` files, bootstrap stubs, and unit tests.
- **CI & Documentation**: Adds `.github/workflows/ci.yml` and `README.md`.
- **Dependencies**: Introduces only the core build, quality, and foundational library dependencies (JUnit 6, AssertJ, SLF4J, Guava, JSpecify, ErrorProne, NullAway, Spotless/Google Java Format, SpotBugs, Checkstyle, JaCoCo, and Foojay resolver).

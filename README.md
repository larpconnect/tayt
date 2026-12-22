# Tayt

[![CI](https://github.com/larpconnect/tayt/actions/workflows/ci.yml/badge.svg)](https://github.com/larpconnect/tayt/actions/workflows/ci.yml)

**Tayt**, also called **Skein**, is a multi-module Java 25 LTS and Gradle 9.9.4 project built around centralized dependency governance, strict static analysis, and automated verification gates.

## Prerequisites

- **Gradle Wrapper (`9.9.4`)**: Checked into the repository (`./gradlew` on Unix/macOS, `gradlew.bat` on Windows) with SHA-256 distribution verification. No separate Gradle installation is required.
- **Java 25 LTS**: Java modules compile and test against `JavaLanguageVersion.of(25)` with `--enable-preview`. If JDK 25 is not installed locally, the `org.gradle.toolchains.foojay-resolver-convention` plugin configured in `settings.gradle.kts` automatically provisions a matching JDK 25 toolchain (requires a JVM such as JDK 21+ to launch the Gradle wrapper).

## Build Architecture

### `build-logic` Convention Plugins

Shared build and quality configuration lives in the `build-logic` included build (see [ADR-0001](adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md)):

| Convention Plugin | Base Gradle Plugin | Purpose |
| --- | --- | --- |
| `tayt-common` | `base`, `com.diffplug.spotless` | Sets `group = "org.larpconnect.tayt"`, reproducible archive defaults, and Spotless `kotlinGradle` formatting on all modules; reactively configures Java 25 toolchain (`--enable-preview`), Spotless `java`, ErrorProne + NullAway, Checkstyle, SpotBugs, JUnit 6, and JaCoCo whenever `JavaPlugin` is present. |
| `tayt-platform` | `java-platform` | Applies `tayt-common` and enables `javaPlatform.allowDependencies()` without activating `JavaPlugin`. |
| `tayt-library` | `java-library` | Applies `tayt-common` and `java-library` for library modules. |
| `tayt-application` | `application` | Applies `tayt-common` and `application` with `--enable-preview` default runtime JVM arguments. |

All external library and plugin versions are declared exclusively in the centralized **Version Catalog** at [`gradle/libs.versions.toml`](gradle/libs.versions.toml) and shared with `build-logic` (see [ADR-0002](adr/0002-centralize-versions-in-catalog-and-platforms.md)).

### Initial Five-Module Layout

Each Java module enforces **Package-to-Module Parity** under `org.larpconnect.tayt.<module>` and JSpecify **Null-Marked** defaults via `package-info.java`:

| Module | Convention Plugin | Top-Level Package | Role |
| --- | --- | --- | --- |
| `:parent` | `tayt-platform` | *(none — Java Platform)* | Imports external BOMs (`junit-bom`) and constrains external dependencies (`assertj-core`, `slf4j-api`, `guava`, `jspecify`) with no bytecode. |
| `:bom` | `tayt-platform` | *(none — Java Platform)* | Imports `:parent` and constrains internal modules (`:test`, `:common`, `:server`) with no bytecode. |
| `:test` | `tayt-library` | `org.larpconnect.tayt.test` | Shared test support library exposing JUnit 6, AssertJ, and JSpecify APIs. |
| `:common` | `tayt-library` | `org.larpconnect.tayt.common` | Shared core library exposing SLF4J, Guava, and JSpecify APIs. |
| `:server` | `tayt-application` | `org.larpconnect.tayt.server` | Executable application module (`ServerApplication`) depending on `:common`. |

### Automated Verification Gates

Running `./gradlew check` enforces:

- **Spotless**: Google Java Format (100-character line wrapping) for `.java` files and consistent formatting for `*.gradle.kts` scripts.
- **Checkstyle**: Google Java Style rules plus repository metric limits (`100` char lines, `500` file SLOC, `50` method SLOC, `10` cyclomatic complexity, `200` NPath complexity) with zero warnings allowed (`maxWarnings = 0`).
- **ErrorProne + NullAway**: Compile-time static bug detection and JSpecify **Null-Marked** enforcement across both main and test sources under `org.larpconnect.tayt`.
- **SpotBugs**: Bytecode static analysis at `Effort.MAX` with XML and HTML reports.
- **JUnit 6 + JaCoCo**: Unit tests on JUnit Platform with XML/HTML coverage reports and minimum thresholds of **85% line coverage** and **90% branch coverage**.

## Common Commands

Verify the pinned Gradle wrapper version:

```bash
./gradlew --version
```

Run all formatting, static analysis, unit test, and coverage verification checks:

```bash
./gradlew check
```

Build and verify all modules (equivalent to CI):

```bash
./gradlew check build
```

Auto-format Java sources and Kotlin Gradle build scripts:

```bash
./gradlew spotlessApply
```

Build the `:server` application distribution:

```bash
./gradlew :server:installDist
```

Run the `:server` bootstrap entry point:

```bash
./gradlew :server:run
```

## Further Reading

- [System Design](DESIGN.md)
- [Technical Glossary](glossary/technical.md)
- [ADR-0001: Convention Plugins](adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md)
- [ADR-0002: Version Catalog and Java Platforms](adr/0002-centralize-versions-in-catalog-and-platforms.md)

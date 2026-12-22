# Tayt

[![CI](https://github.com/larpconnect/tayt/actions/workflows/ci.yml/badge.svg)](https://github.com/larpconnect/tayt/actions/workflows/ci.yml)

**Tayt**, also called **Skein**, is a multi-module Java 25 LTS and Gradle project built around centralized dependency governance, strict static analysis, and automated verification gates.

## Build Architecture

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

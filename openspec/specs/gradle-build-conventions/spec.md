# gradle-build-conventions Specification

## Purpose
Defines the pinned Gradle wrapper, automatic Java 25 LTS toolchain resolution, `build-logic` **Convention Plugins**, and mandatory formatting, static analysis, and JaCoCo coverage gates enforced across **Tayt** modules.

## Requirements

### Requirement: Gradle wrapper and Java 25 toolchain provisioning
The build system SHALL ship a pinned Gradle `9.9.4` wrapper with checksum verification and configure the `org.gradle.toolchains.foojay-resolver-convention` plugin to resolve a Java 25 LTS toolchain automatically.

#### Scenario: Running build tasks on a clean environment with the wrapper
- **GIVEN** a checkout of the repository containing `gradlew`, `gradlew.bat`, and `gradle/wrapper/`
- **WHEN** a developer runs `./gradlew --version`
- **THEN** Gradle reports version `9.9.4` and verifies the wrapper distribution checksum

#### Scenario: Compiling without a preinstalled JDK 25
- **GIVEN** `org.gradle.toolchains.foojay-resolver-convention` is configured in `settings.gradle.kts` and Java modules request `JavaLanguageVersion.of(25)`
- **WHEN** a Java compilation task executes on a host without a local JDK 25 installation
- **THEN** Gradle automatically downloads and uses a JDK 25 toolchain via Foojay

### Requirement: Build-logic convention plugins
The `build-logic` included build MUST define `tayt-common` as the shared base **Convention Plugin** applied by `tayt-library`, `tayt-application`, and `tayt-platform`, which wrap Gradle's `java-library`, `application`, and `java-platform` plugins respectively.

#### Scenario: Shared `tayt-common` conventions apply across all archetype plugins
- **GIVEN** `tayt-library`, `tayt-application`, and `tayt-platform` each apply `tayt-common`
- **WHEN** subprojects applying those plugins are evaluated
- **THEN** every subproject receives shared base metadata (`group = "org.larpconnect.tayt"`), reproducible archive settings, and Spotless `kotlinGradle` formatting, while Java-only plugins and quality gates activate reactively only when `JavaPlugin` is present

#### Scenario: Applying `tayt-library` to a library module
- **GIVEN** a subproject applies the `tayt-library` **Convention Plugin**
- **WHEN** the project configuration is evaluated
- **THEN** the subproject has `tayt-common`, the `java-library` plugin, Java 25 toolchain, JUnit Platform test configuration, and all code quality and coverage verification tasks applied

#### Scenario: Applying `tayt-application` to the server module
- **GIVEN** the `:server` subproject applies the `tayt-application` **Convention Plugin**
- **WHEN** the project configuration is evaluated
- **THEN** the subproject has `tayt-common`, the `application` plugin, Java 25 toolchain, JUnit Platform test configuration, and all code quality and coverage verification tasks applied

#### Scenario: Applying `tayt-platform` to platform modules
- **GIVEN** `:parent` or `:bom` applies the `tayt-platform` **Convention Plugin**
- **WHEN** the project configuration is evaluated
- **THEN** the subproject has `tayt-common` and the `java-platform` plugin applied, does not apply `JavaPlugin`, and produces dependency constraints without compiled bytecode

### Requirement: Automated code formatting and static analysis gates
Both `tayt-library` and `tayt-application` SHALL enforce Spotless (Google Java Format with 100-character line wrapping), Checkstyle (maximum 500 file SLOC, 50 method SLOC, 10 cyclomatic complexity, and 200 NPath complexity), ErrorProne with NullAway in JSpecify **Null-Marked** mode, and SpotBugs as part of `./gradlew check`.

#### Scenario: Clean source files pass all static quality gates
- **GIVEN** Java source and test files conform to Google Java Format, Checkstyle metric limits, ErrorProne/NullAway **Null-Marked** checks, and SpotBugs rules
- **WHEN** `./gradlew check` executes
- **THEN** `spotlessCheck`, `checkstyleMain`, `checkstyleTest`, compilation with ErrorProne and NullAway, `spotbugsMain`, and `spotbugsTest` all pass

#### Scenario: Non-conforming code fails verification
- **GIVEN** a Java source file violates Google Java Format, exceeds a Checkstyle metric limit, introduces an unchecked nullability error in a **Null-Marked** package, or triggers a SpotBugs finding
- **WHEN** `./gradlew check` executes
- **THEN** the corresponding verification task fails the build with a non-zero exit status

### Requirement: JaCoCo test coverage thresholds
Both `tayt-library` and `tayt-application` SHALL enforce minimum JaCoCo coverage thresholds of 85% line coverage and 90% branch coverage during `./gradlew check`.

#### Scenario: Module meets coverage minimums
- **GIVEN** a Java module's unit tests achieve at least 85% line coverage and at least 90% branch coverage
- **WHEN** `./gradlew check` executes
- **THEN** `jacocoTestCoverageVerification` succeeds

#### Scenario: Module falls below coverage minimums
- **GIVEN** a Java module's unit tests fall below 85% line coverage or below 90% branch coverage
- **WHEN** `./gradlew check` executes
- **THEN** `jacocoTestCoverageVerification` fails the build with a non-zero exit status

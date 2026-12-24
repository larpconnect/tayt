## ADDED Requirements

### Requirement: Frontend formatting, static analysis, contract drift, and Vitest coverage gates
The `tayt-frontend` **Convention Plugin** SHALL auto-provision a pinned Node.js 26 LTS runtime and wire Spotless Biome formatting, OpenAPI TypeScript drift verification, strict TypeScript compilation, Biome linting, and Vitest coverage gates (minimum `85%` line and `90%` branch) into `./gradlew check`, plus Vite bundle assembly into `./gradlew build`.

#### Scenario: Clean frontend sources pass all formatting, static, contract, and coverage gates
- **GIVEN** `:frontend` TypeScript, TSX, CSS, JSON, and HTML sources conform to Spotless and Biome rules, match `openapi.json` TypeScript types, compile under strict TypeScript flags, and achieve at least `85%` line coverage and `90%` branch coverage in Vitest
- **WHEN** `./gradlew check build` executes on a host without a preinstalled global Node.js toolchain
- **THEN** Gradle downloads the pinned Node.js 26 LTS distribution, passes `spotlessCheck`, OpenAPI TypeScript drift check, `tsc --noEmit`, Biome lint, and Vitest coverage thresholds, and assembles the production static bundle under `frontend/build/dist`

#### Scenario: Non-conforming or under-tested frontend code fails Gradle verification
- **GIVEN** a file in `:frontend` violates Biome formatting or lint rules, introduces a TypeScript type or OpenAPI schema mismatch, or drops Vitest coverage below `85%` line or `90%` branch thresholds
- **WHEN** `./gradlew :frontend:check` (or `./gradlew check`) executes
- **THEN** the corresponding Gradle verification task fails the build with a non-zero exit status

## MODIFIED Requirements

### Requirement: Build-logic convention plugins
The `build-logic` included build MUST define `tayt-common` as the shared base **Convention Plugin** applied by `tayt-library`, `tayt-application`, `tayt-platform`, and `tayt-frontend`, which wrap Gradle's `java-library`, `application`, `java-platform`, and `com.github.node-gradle.node` plugins respectively.

#### Scenario: Shared `tayt-common` conventions apply across all archetype plugins
- **GIVEN** `tayt-library`, `tayt-application`, `tayt-platform`, and `tayt-frontend` each apply `tayt-common`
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

#### Scenario: Applying `tayt-frontend` to the frontend module
- **GIVEN** the `:frontend` subproject applies the `tayt-frontend` **Convention Plugin**
- **WHEN** the project configuration is evaluated
- **THEN** the subproject has `tayt-common` and `com.github.node-gradle.node` applied with pinned Node.js 26 LTS auto-download enabled, does not apply `JavaPlugin`, and wires Spotless Biome formatting, static verification, Vitest coverage gates, and Vite bundle assembly into Gradle `check` and `build`

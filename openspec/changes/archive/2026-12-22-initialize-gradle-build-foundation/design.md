## Context

**Tayt** is currently a greenfield repository containing design documentation (`DESIGN.md`), agent rules (`AGENTS.md`), glossaries (`glossary/business.md`, `glossary/technical.md`), OpenSpec tooling (`openspec/`), and agent skills (`.agents/skills/`). No Gradle wrapper, `build-logic`, source modules, CI workflow, or `README.md` exist yet.

Before authoring this design, the repository root was checked for prior architectural decision records: `adr/` does not yet exist, so no prior ADRs are currently in force.

The design supports the motivation in `proposal.md` and satisfies the requirements in `specs/gradle-build-conventions/spec.md`, `specs/module-dependency-graph/spec.md`, and `specs/build-ci-and-docs/spec.md`.

## Goals / Non-Goals

**Goals:**
- Provide a reproducible Gradle `9.9.4` wrapper with checksum verification and automatic JDK 25 LTS provisioning via `org.gradle.toolchains.foojay-resolver-convention` (`1.0.0`).
- Centralize build and quality conventions inside `build-logic` with a shared `tayt-common` **Convention Plugin** applied by `tayt-library`, `tayt-application`, and `tayt-platform`.
- Centralize all plugin and library versions in `gradle/libs.versions.toml` and share it across the root build and `build-logic`.
- Establish the initial five-module acyclic layout (`:parent`, `:bom`, `:test`, `:common`, `:server`) enforcing **Package-to-Module Parity** under `org.larpconnect.tayt.<module>` and JSpecify **Null-Marked** defaults.
- Verify the full toolchain end-to-end with minimal non-functional bootstrap/smoke stubs covered by JUnit 6 unit tests.
- Add `.github/workflows/ci.yml` running `./gradlew check build` and `README.md` documenting build and verification workflows.

**Non-Goals:**
- Implementing functional domain logic or Spring Boot runtime behavior.
- Adding deferred modules from `DESIGN.md` or `AGENTS.md` (such as `:api`, `:db`, `:messaging`, `:media`, `:cache`, `:migration`, `:integration`, or `web`).
- Declaring runtime dependencies not needed by this build foundation (such as Spring Boot, Hibernate, PostgreSQL, RabbitMQ, Caffeine, Jackson, Resilience4j, Mockito, Testcontainers, Cucumber, or ArchUnit).
- Publishing artifacts to external Maven repositories.

## Decisions

### 1. Gradle 9.9.4 Wrapper, Foojay Toolchain Resolution, and Preview Flags
- **Choice**: Generate the Gradle `9.9.4` wrapper with distribution SHA-256 verification (`distributionSha256Sum` in `gradle/wrapper/gradle-wrapper.properties`), apply `org.gradle.toolchains.foojay-resolver-convention` version `1.0.0` in `settings.gradle.kts`, configure `JavaLanguageVersion.of(25)` across Java modules, and enable Gradle's configuration cache and build cache in `gradle.properties` (with the Gradle daemon enabled by default). Include `--enable-preview` for Java 25 compilation, test execution, and `:server` runtime per `.agents/skills/tayt-java/SKILL.md`.
- **Rationale**: Pinning `9.9.4` adopts the latest stable Gradle `9.9.x` patch while remaining aligned with the `9.9+` requirement in `DESIGN.md`. Foojay ensures developers and CI environments without a preinstalled JDK 25 automatically obtain a matching toolchain. Configuration and build caches reduce incremental verification time.
- **Alternatives considered**:
  - *Gradle `9.9.1`*: Superseded by patch release `9.9.4` with bug fixes and identical minor compatibility.
  - *System-installed JDK without Foojay*: Fails on environments like Ubuntu 24.04 where only JDK 21 is preinstalled.

### 2. `build-logic` Included Build with Shared `tayt-common` and Three Archetype Convention Plugins
- **Choice**: Implement `build-logic` as a Gradle included build (`includeBuild("build-logic")` in `settings.gradle.kts`) using Kotlin DSL precompiled script plugins exposing `tayt-common` as the shared base **Convention Plugin** applied by the three module-archetype **Convention Plugins**:
  - `tayt-common`: applies `base` and `com.diffplug.spotless` unconditionally across all subprojects (setting `group = "org.larpconnect.tayt"`, reproducible archive defaults, and Spotless `kotlinGradle` formatting for `*.gradle.kts` scripts), and reactively configures the Java 25 toolchain (`JavaLanguageVersion.of(25)` with `--enable-preview`), Spotless `java` (`googleJavaFormat`), `net.ltgt.errorprone` + NullAway (JSpecify mode), `checkstyle`, `com.github.spotbugs`, JUnit 6 Platform, and `jacoco` (85% line / 90% branch) inside `plugins.withType<JavaPlugin> { ... }`.
  - `tayt-library`: applies `tayt-common` and `java-library`.
  - `tayt-application`: applies `tayt-common` and `application` (plus `--enable-preview` JVM args for `run` and distribution scripts).
  - `tayt-platform`: applies `tayt-common` and `java-platform` and enables `javaPlatform.allowDependencies()`.
- **Rationale**: Precompiled Kotlin DSL plugins in `build-logic` isolate build logic cleanly, support type-safe accessors, and avoid legacy `buildSrc` invalidation penalties. Placing shared base conventions and reactive `JavaPlugin` quality gates in `tayt-common` uses idiomatic Gradle plugin composition across all three archetype plugins while ensuring `:parent` and `:bom` (`java-platform`) never inherit Java compilation or bytecode analysis tasks.
- **Note on `tayt-library` base plugin**: The initial prompt phrased the three base plugins as "java platform, java application, and java platform"; `tayt-library` is intentionally backed by Gradle's `java-library` plugin so `:test` and `:common` can expose `api` dependencies, compile Java 25 sources, and run static analysis and tests, while `tayt-platform` wraps `java-platform`.
- **Alternatives considered**:
  - *Root `subprojects {}` block*: Couples all projects to the root build script, breaks Gradle configuration-cache isolation, and makes plugin composition harder to test.
  - *Internal Kotlin helper function without `tayt-common`*: Prevents composing non-Java shared conventions cleanly as a Gradle plugin across `tayt-platform`, `tayt-library`, and `tayt-application`.

### 3. Centralized Version Catalog and Dual Java Platforms (`:parent` and `:bom`)
- **Choice**: Store all external library and plugin versions in `gradle/libs.versions.toml` and mount it in both the root build (automatically) and `build-logic/settings.gradle.kts` (`from(files("../gradle/libs.versions.toml"))`). Declare the following verified latest stable versions at foundation creation time:

| Coordinate / Plugin | Version | Purpose |
| --- | --- | --- |
| `org.gradle.toolchains.foojay-resolver-convention` | `1.0.0` | JDK 25 toolchain resolution |
| `com.diffplug.spotless` | `8.12.0` | Formatting verification and apply |
| `com.google.googlejavaformat:google-java-format` | `2.0.0` | Spotless Google Java Format engine |
| `net.ltgt.errorprone` | `5.2.0` | ErrorProne Gradle integration |
| `com.google.errorprone:error_prone_core` | `2.54.0` | Compile-time static bug checker |
| `com.uber.nullaway:nullaway` | `0.14.4` | JSpecify nullability enforcement |
| `com.github.spotbugs` | `6.5.15` | SpotBugs Gradle integration |
| `com.github.spotbugs:spotbugs` | `4.10.5` | Bytecode static analysis engine |
| `com.puppycrawl.tools:checkstyle` | `14.5.0` | Style and metric limit enforcement |
| `org.jacoco` | `0.8.16` | Coverage reporting and thresholds |
| `org.junit:junit-bom` | `6.1.3` | JUnit 6 BOM (`junit-jupiter`, `junit-platform-launcher`) |
| `org.assertj:assertj-core` | `3.27.7` | Fluent test assertions |
| `org.slf4j:slf4j-api` | `2.0.20` | Logging API facade |
| `com.google.guava:guava` | `33.8.0-jre` | Core immutable collections and utilities |
| `org.jspecify:jspecify` | `1.0.1` | `@NullMarked` / `@Nullable` annotations |

  - `:parent` applies `tayt-platform`, imports `api(platform(libs.junit.bom))`, and adds `constraints { api(...) }` for `assertj-core`, `slf4j-api`, `guava`, and `jspecify` (no runtime code, no bytecode).
  - `:bom` applies `tayt-platform`, declares `api(platform(project(":parent")))`, and adds `constraints { api(project(":test")); api(project(":common")); api(project(":server")) }`.
- **Rationale**: Separating external constraints (`:parent`) from internal module constraints (`:bom`) keeps third-party alignment decoupled from repository module topology while using a single **Version Catalog** as the sole source of version strings.
- **Alternatives considered**:
  - *Single combined platform*: Blurs external third-party BOM management with internal module publication constraints.
  - *Duplicate version declarations in `build-logic`*: Causes version drift between convention plugins and project builds.

### 4. Initial Five-Module Dependency Graph and `:test` Self-Testing Semantics
- **Choice**: Register exactly five subprojects in `settings.gradle.kts`: `:parent`, `:bom`, `:test`, `:common`, and `:server`.
  - `:test` (`tayt-library`):
    - `implementation(platform(project(":parent")))`
    - `api(libs.junit.jupiter)`
    - `api(libs.assertj.core)`
    - `api(libs.jspecify)` (needed on the compile/annotation surface for `@NullMarked` packages)
    - `testRuntimeOnly(libs.junit.platform.launcher)`
    - Note: Gradle's `java-library` plugin automatically places `:test`'s `main` output and its `api` dependencies onto `:test`'s `testImplementation` and `testRuntimeClasspath`. This allows `:test` to test itself using its own utilities and JUnit 6/AssertJ exports without declaring an illegal circular `testImplementation(project(":test"))` self-dependency.
  - `:common` (`tayt-library`):
    - `implementation(platform(project(":parent")))`
    - `api(libs.slf4j.api)`
    - `api(libs.guava)`
    - `api(libs.jspecify)`
    - `testImplementation(project(":test"))`
    - `testRuntimeOnly(libs.junit.platform.launcher)`
  - `:server` (`tayt-application`):
    - `implementation(platform(project(":parent")))`
    - `implementation(project(":common"))`
    - `implementation(libs.jspecify)`
    - `testImplementation(project(":test"))`
    - `testRuntimeOnly(libs.junit.platform.launcher)`
    - `application { mainClass.set("org.larpconnect.tayt.server.ServerApplication") }`
- **Rationale**: Preserves a strict DAG (`:server -> :common -> :parent`, `:server/test -> :test -> :parent`, `:bom -> :parent, :test, :common, :server`) with zero cycles while providing every declared `api`, `implementation`, and `testImplementation` dependency.
- **Alternatives considered**:
  - *Self-referencing `testImplementation(project(":test"))`*: Rejected because Gradle treats self-project dependencies in `testImplementation` as circular dependency errors.
  - *Pre-creating all 12 planned modules*: Explicitly excluded by the task scope.

### 5. Quality Gate Configuration and Enforcement Thresholds
- **Choice**: Wire cross-cutting and Java quality checks inside `tayt-common.gradle.kts` (`kotlinGradle` Spotless unconditionally; Java-only checks inside `plugins.withType<JavaPlugin> { ... }`) so `./gradlew check` enforces:
  - **Spotless**: `kotlinGradle` formatting on `*.gradle.kts` files across all modules (using whitespace/trailing-newline rules without adding unnecessary `ktfmt` dependencies), and `java` target with `googleJavaFormat(libs.versions.googleJavaFormat)` (100-column wrapping via `google-java-format` standard style) on Java modules.
  - **ErrorProne + NullAway**: Enabled for both `compileJava` and `compileTestJava` with `-Xep:NullAway:ERROR` (via `error("NullAway")`), `option("NullAway:JSpecifyMode", "true")`, and `option("NullAway:AnnotatedPackages", "org.larpconnect.tayt")`.
  - **Checkstyle**: `config/checkstyle/checkstyle.xml` configured with Google Java Style rules plus explicit metric checks from `AGENTS.md`: `LineLength` max `100`, `FileLength` max `500`, `MethodLength` max `50`, `CyclomaticComplexity` max `10`, and `NPathComplexity` max `200`, with `isIgnoreFailures = false` and `maxWarnings = 0`.
  - **SpotBugs**: `effort = Effort.MAX`, `reportLevel = Confidence.DEFAULT`, `ignoreFailures = false`, XML/HTML reports enabled, and an empty starter filter at `config/spotbugs/exclude.xml`.
  - **JaCoCo**: `jacocoTestReport` (XML and HTML enabled) finalized after `test`, and `jacocoTestCoverageVerification` wired into `check` enforcing `LINE` `COVEREDRATIO >= 0.85` and `BRANCH` `COVEREDRATIO >= 0.90`.
- **Rationale**: Embedding all checks in `tayt-common` ensures every current and future module receives identical base conventions and every Java module receives identical quality gates automatically. Running ErrorProne and NullAway on both main and test sources catches nullability mistakes immediately.
- **Alternatives considered**:
  - *Warning-only mode for initial bootstrap*: Delays enforcement and risks accumulating style/nullability debt before the first domain module lands.
  - *Running Spotless only in CI*: Causes slow feedback loops compared to enforcing `spotlessCheck` in `./gradlew check` locally.

### 6. Package Namespace and Minimal Tested Bootstrap Smoke Stubs
- **Choice**: Standardize the root package namespace to `org.larpconnect.tayt.<module>` (matching `glossary/technical.md` and confirmed during planning), giving:
  - `:test` -> `org.larpconnect.tayt.test` (`package-info.java` with `@NullMarked`, a minimal non-functional final utility/stub class such as `TestBootstrap` returning a non-null marker value, and `TestBootstrapTest` exercising it with AssertJ).
  - `:common` -> `org.larpconnect.tayt.common` (`package-info.java` with `@NullMarked`, a minimal non-functional final stub class such as `CommonBootstrap` referencing SLF4J/Guava minimally or providing a pure marker method, and `CommonBootstrapTest` using `:test`).
  - `:server` -> `org.larpconnect.tayt.server` (`package-info.java` with `@NullMarked`, `ServerApplication` as the `final` entry-point class whose `main` method delegates to a minimal package-private helper exercising `:common` cleanly without functional behavior or `System.out.println`, and `ServerApplicationTest` using `:test`).
- **Rationale**: Minimal tested stubs prove that compilation with Java 25, `@NullMarked` package descriptors, ErrorProne/NullAway, SpotBugs, Checkstyle, Spotless, JUnit 6 discovery, JaCoCo 85%/90% thresholds, and `:server` distribution packaging all execute for real in CI instead of silently skipping empty source sets.
- **Alternatives considered**:
  - *Empty source directories*: Leaves Java compiler, ErrorProne/NullAway, SpotBugs, Checkstyle, and JaCoCo gates unverified until future feature PRs.
  - *`org.larpconnect.merkhet.<module>` or `org.larpconnect.<module>`*: Rejected in favor of `org.larpconnect.tayt.<module>` as defined in `glossary/technical.md`.

### 7. GitHub Actions CI Workflow and `README.md`
- **Choice**: Add `.github/workflows/ci.yml` triggered on `push` (to `main`) and `pull_request`, with least-privilege `permissions: contents: read`, running on `ubuntu-latest` using `actions/checkout`, `actions/setup-java` (Temurin JDK 25), and `gradle/actions/setup-gradle`, executing `./gradlew check build`, and uploading `**/build/reports/**` artifacts on failure (`if: failure()`). Add `README.md` documenting Java 25 / Gradle wrapper prerequisites, the initial five-module table, and wrapper commands (`./gradlew build`, `./gradlew check`, `./gradlew spotlessApply`, `./gradlew :server:run`).
- **Rationale**: Running `./gradlew check build` guarantees formatting, static analysis, unit tests, coverage thresholds, and `:server` packaging are verified identically on every PR and push.
- **Alternatives considered**:
  - *Splitting into many parallel CI jobs*: Unnecessary overhead for a five-module skeleton with minimal source files; can be revisited once `:integration` Testcontainers suites exist.

## Risks / Trade-offs

- **Java 25 `--enable-preview` bytecode compatibility with static analysis tools** -> SpotBugs `4.10.5`, JaCoCo `0.8.16`, Checkstyle `14.5.0`, or `google-java-format` `2.0.0` may reject preview classfile major/minor version `69.65535` or new syntax if upstream support lags. *Mitigation*: Verify all tasks against JDK 25 during implementation; if a tool cannot parse `--enable-preview` bytecode, keep preview flags scoped to supported tasks or document a targeted adjustment before relaxing any gate.
- **JaCoCo 90% branch coverage vs compiler-generated branches** -> Java `record` `equals(Object)` and `hashCode()` synthesize hidden branches that can trip the 90% branch threshold on trivial stubs. *Mitigation*: Keep bootstrap stubs branch-minimal `final` classes (or explicitly test every generated branch) so JaCoCo passes at 100% on initial stubs.
- **Documentation drift on root Java package prefix** -> `AGENTS.md` still references `org.larpconnect.merkhet.<module>` and `DESIGN.md` references `org.larpconnect.<module>`, whereas `glossary/technical.md` specifies `org.larpconnect.tayt`. *Mitigation*: Enforce `org.larpconnect.tayt.<module>` in this foundation and note follow-up alignment of `AGENTS.md` and `DESIGN.md` outside this change.
- **Checkstyle Google rules vs `google-java-format` 2.0.0 disagreements** -> Certain whitespace or Javadoc rules can conflict between Checkstyle and Spotless. *Mitigation*: Tune `config/checkstyle/checkstyle.xml` during initial bootstrap so Spotless-formatted code passes Checkstyle with zero warnings without weakening the repository metric limits (`LineLength=100`, `FileLength=500`, `MethodLength=50`, `CyclomaticComplexity=10`, `NPathComplexity=200`).
- **SpotBugs annotation / JSpecify interaction** -> SpotBugs may emit false positives on `@NullMarked` classes unless configured consistently. *Mitigation*: Start with an empty `config/spotbugs/exclude.xml` and only add narrowly documented exclusions if an upstream SpotBugs bug occurs against JSpecify annotations.

## Migration Plan

This is a greenfield build initialization with no deployed runtime or persisted data to migrate. If the foundation change needs to be rolled back, revert the implementation commit(s) to return to the documentation-only baseline.

## Open Questions

None. Both durable architectural decisions have been reviewed and accepted (`adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` and `adr/0002-centralize-versions-in-catalog-and-platforms.md`).

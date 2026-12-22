## 1. Gradle Wrapper, Root Configuration, and Version Catalog

- [x] 1.1 Initialize the Gradle `9.9.4` wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, and `gradle/wrapper/gradle-wrapper.properties` with `distributionSha256Sum` verification) and verify `./gradlew --version` reports `9.9.4`.
- [x] 1.2 Configure `gradle.properties` (enabling configuration cache, build cache, parallel execution, and daemon) and root `settings.gradle.kts` (`rootProject.name = "tayt"`, `includeBuild("build-logic")`, `org.gradle.toolchains.foojay-resolver-convention` `1.0.0`, centralized Maven Central repository resolution, and subprojects `:parent`, `:bom`, `:test`, `:common`, `:server`).
- [x] 1.3 Create `gradle/libs.versions.toml` declaring only the verified foundation plugin and library versions from `design.md` (Foojay, Spotless, Google Java Format, ErrorProne, NullAway, SpotBugs, Checkstyle, JaCoCo, JUnit 6 BOM, AssertJ, SLF4J, Guava, JSpecify) plus minimal root `build.gradle.kts` lifecycle wiring if needed.

## 2. `build-logic` Convention Plugins and Static Analysis Config

- [x] 2.1 Create `build-logic/settings.gradle.kts` (mounting `../gradle/libs.versions.toml`) and `build-logic/build.gradle.kts` (`kotlin-dsl` plugin with Spotless, ErrorProne, and SpotBugs plugin dependencies resolved from the **Version Catalog**).
- [x] 2.2 Create `config/checkstyle/checkstyle.xml` (Google Java Style rules plus `LineLength=100`, `FileLength=500`, `MethodLength=50`, `CyclomaticComplexity=10`, `NPathComplexity=200`) and starter `config/spotbugs/exclude.xml`.
- [x] 2.3 Implement `tayt-common.gradle.kts` applying shared project conventions (`base`, `group = "org.larpconnect.tayt"`, reproducible archive defaults, Spotless `kotlinGradle` formatting) across all modules and reactively configuring Java 25 toolchain (`JavaLanguageVersion.of(25)` with `--enable-preview`), Spotless `java` (`googleJavaFormat`), ErrorProne + NullAway (JSpecify **Null-Marked** mode on `org.larpconnect.tayt`), Checkstyle (`maxWarnings = 0`), SpotBugs (`effort = MAX`), JUnit 6 Platform, and JaCoCo (`85%` line / `90%` branch thresholds) inside `plugins.withType<JavaPlugin>` per `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md`.
- [x] 2.4 Implement `tayt-platform.gradle.kts` (`tayt-common` + `java-platform` with `javaPlatform.allowDependencies()`), `tayt-library.gradle.kts` (`tayt-common` + `java-library`), and `tayt-application.gradle.kts` (`tayt-common` + `application` with `--enable-preview` runtime JVM arguments).

## 3. Platform and Library Modules (`:parent`, `:bom`, `:test`, `:common`)

- [x] 3.1 Create `parent/build.gradle.kts` (`tayt-platform`, `junit-bom` import, and external dependency constraints only) and `bom/build.gradle.kts` (`tayt-platform`, `api(platform(project(":parent")))`, and constraints for `:test`, `:common`, `:server`) per `adr/0002-centralize-versions-in-catalog-and-platforms.md`.
- [x] 3.2 Create `test/build.gradle.kts` (`tayt-library`, `:parent` platform, `api` JUnit 6 and AssertJ, `api` JSpecify, `testRuntimeOnly` `junit-platform-launcher`), `@NullMarked` `package-info.java` in `org.larpconnect.tayt.test`, a minimal non-functional bootstrap stub, and unit tests passing all quality and JaCoCo coverage gates.
- [x] 3.3 Create `common/build.gradle.kts` (`tayt-library`, `:parent` platform, `api` SLF4J and Guava, `api` JSpecify, `testImplementation(project(":test"))`, `testRuntimeOnly` `junit-platform-launcher`), `@NullMarked` `package-info.java` in `org.larpconnect.tayt.common`, a minimal non-functional bootstrap stub, and unit tests passing all quality and JaCoCo coverage gates.

## 4. Application Module (`:server`)

- [x] 4.1 Create `server/build.gradle.kts` (`tayt-application`, `:parent` platform, `implementation(project(":common"))`, `implementation(libs.jspecify)`, `testImplementation(project(":test"))`, `testRuntimeOnly` `junit-platform-launcher`, and `mainClass` set to `org.larpconnect.tayt.server.ServerApplication`).
- [x] 4.2 Add `@NullMarked` `package-info.java` in `org.larpconnect.tayt.server`, a minimal non-functional `ServerApplication` bootstrap entry point, and `ServerApplicationTest` passing `./gradlew :server:check :server:installDist`.

## 5. CI Workflow, Documentation, and Final Validation

- [ ] 5.1 Create `.github/workflows/ci.yml` running `./gradlew check build` on JDK 25 across pushes and pull requests and uploading verification report artifacts on failure, and verify the workflow passes when pushed.
- [x] 5.2 Write `README.md` documenting Java 25 / Foojay prerequisites, the five-module layout and `build-logic` **Convention Plugins**, and wrapper commands for building, verifying, formatting, and running `:server`.
- [x] 5.3 Run `./gradlew check build` end-to-end and run `openspec validate initialize-gradle-build-foundation --type change --strict` before archiving the change.

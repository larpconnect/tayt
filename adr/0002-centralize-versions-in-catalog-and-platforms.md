---
status: "accepted"
date: 2026-12-21
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md) and initialize-gradle-build-foundation change
informed: All Tayt contributors and agents
---

# ADR-0002: Centralize Versions in `gradle/libs.versions.toml` and Dual Java Platforms (`:parent` and `:bom`)

## Context and Problem Statement

**Tayt** enforces strict dependency upgradability and an acyclic multi-module Gradle layout (`:parent`, `:bom`, `:test`, `:common`, `:server`, expanding later to the modules outlined in `DESIGN.md` and `AGENTS.md`). Scattering version strings across individual subproject scripts and `build-logic` causes version skew, complicates upgrades, and blurs the boundary between external third-party dependency constraints and internal module alignment.

How should external library versions, Gradle plugin versions, and internal module dependency constraints be governed across the repository?

## Decision Drivers

- Maintain a single source of truth for all third-party library and plugin versions (`gradle/libs.versions.toml`).
- Keep `build-logic` plugin/tool versions synchronized with subproject library versions.
- Separate external BOM imports and version constraints (`:parent`) from internal module constraints (`:bom`).
- Prevent circular dependencies and enforce **Package-to-Module Parity** (`org.larpconnect.tayt.<module>`).
- Avoid introducing unrequested runtime dependencies or premature modules in the initial build foundation.

## Considered Options

- Single **Version Catalog** (`gradle/libs.versions.toml`) feeding both `build-logic` and root builds, paired with `:parent` (external BOMs/constraints) and `:bom` (internal module constraints) **Java Platforms**.
- Single **Version Catalog** without `:parent` or `:bom` **Java Platform** modules.
- Single combined platform module mixing external third-party BOMs and internal project constraints.
- Hardcoded version strings or Gradle `ext` properties inside individual `build.gradle.kts` files.

## Decision Outcome

Chosen option: "Single **Version Catalog** (`gradle/libs.versions.toml`) feeding both `build-logic` and root builds, paired with `:parent` (external BOMs/constraints) and `:bom` (internal module constraints) **Java Platforms**", because it guarantees one canonical place for dependency versions while cleanly separating external dependency governance (`:parent`) from internal module alignment (`:bom`).

- `gradle/libs.versions.toml` declares only the foundation versions and coordinates (Foojay resolver, Spotless/Google Java Format, ErrorProne, NullAway, SpotBugs, Checkstyle, JaCoCo, JUnit 6 BOM, AssertJ, SLF4J, Guava, and JSpecify).
- `build-logic/settings.gradle.kts` mounts `../gradle/libs.versions.toml` so plugin and analyzer tool versions stay unified with the main build.
- `:parent` applies `tayt-platform`, imports `junit-bom`, and constrains external libraries (`assertj-core`, `slf4j-api`, `guava`, `jspecify`) with no compiled bytecode.
- `:bom` applies `tayt-platform`, imports `:parent`, and constrains internal modules (`:test`, `:common`, `:server`).
- In `:test`, Gradle's `java-library` wiring supplies `:test`'s main output and `api` exports (JUnit 6 and AssertJ) to its own test classpath without creating a circular self-dependency.

### Consequences

- Good, because upgrading any external dependency or static analyzer version requires editing exactly one entry in `gradle/libs.versions.toml`.
- Good, because external consumers or future subprojects can align strictly on external dependencies via `:parent` or align across internal modules as well via `:bom`.
- Good, because the dependency graph remains strictly acyclic (`:server -> :common -> :parent`, `:server/test -> :test -> :parent`, `:bom -> :parent, :test, :common, :server`).
- Bad, because `:parent` and `:bom` add two lightweight platform subprojects to the repository structure and require updating `:bom` whenever a new internal module is introduced.
- Bad, because `build-logic` still requires a brief `settings.gradle.kts` wiring block to consume the root `gradle/libs.versions.toml`.

### Confirmation

- No subproject or `build-logic` script hardcodes duplicate third-party version strings outside `gradle/libs.versions.toml`.
- `:parent` declares only external BOM imports and dependency constraints; `:bom` declares `:parent` and constraints for `:test`, `:common`, and `:server`.
- `settings.gradle.kts` includes only `:parent`, `:bom`, `:test`, `:common`, and `:server` (plus `includeBuild("build-logic")`).
- Gradle dependency resolution completes cleanly with zero circular dependencies.

## Pros and Cons of the Options

### Single **Version Catalog** with dual `:parent` and `:bom` **Java Platforms**

Centralize raw versions in `gradle/libs.versions.toml`, external constraints in `:parent`, and internal module constraints in `:bom`.

- Good, because it aligns with the repository layout specified in `DESIGN.md` and `AGENTS.md`.
- Good, because external dependency policies stay cleanly decoupled from internal module topology.
- Neutral, because new internal modules must be registered in both `settings.gradle.kts` and `bom/build.gradle.kts`.
- Bad, because it introduces slightly more initial wiring than omitting platform modules.

### Single **Version Catalog** without platform modules

Use `gradle/libs.versions.toml` directly from every module with no `:parent` or `:bom`.

- Good, because it removes two subprojects from `settings.gradle.kts`.
- Bad, because transitive third-party constraints and internal module alignment cannot be exported as composable Gradle **Java Platforms**.

### Single combined platform module

Merge external BOM imports and internal module constraints into one platform module.

- Good, because it eliminates one platform subproject.
- Bad, because it couples external dependency constraint inheritance to internal module graph entries, preventing library modules from importing external constraints without referencing sibling/application modules.

### Hardcoded versions or `ext` properties

Declare version strings per script or in root `ext` maps.

- Good, because it requires no catalog file.
- Bad, because it invites version drift, loses type-safe accessors, and undermines reproducible upgrades.

## More Information

- Related change: `openspec/changes/initialize-gradle-build-foundation/design.md`
- Related spec: `openspec/changes/initialize-gradle-build-foundation/specs/module-dependency-graph/spec.md`
- Revisit trigger: When external artifact publication is enabled or when deferred modules are added to the DAG.

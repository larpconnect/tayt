---
status: "accepted"
date: 2026-12-22
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/technical.md) and bootstrap-serving-infrastructure change
informed: All Tayt contributors and agents
---

# ADR-0003: Wire Spring Modules via Explicit `@Configuration(proxyBeanMethods = false)` Classes Assembled at `:server`

## Context and Problem Statement

**Tayt** is introducing Spring Boot `4.2.1` across an expanding acyclic multi-module Gradle DAG (`:common`, `:api`, `:server`, and upcoming library modules such as `:db`, `:messaging`, `:cache`, and `:media`). Default Spring Boot idioms rely on broad `@ComponentScan` across shared base packages (`org.larpconnect.tayt`) and CGLIB-proxied `@Configuration` classes, which obscure module boundaries, allow silent cross-module bean coupling, add reflection/startup overhead, and complicate isolated slice testing.

How should Spring beans be declared inside **Tayt** library modules and composed into the runnable application?

## Decision Drivers

- Preserve strict module boundaries and **Package-to-Module Parity** (`org.larpconnect.tayt.<module>`) across the Gradle DAG.
- Eliminate broad cross-module classpath scanning and unnecessary CGLIB configuration subclassing (`proxyBeanMethods = false`) for AOT-cache compatibility on Java 25.
- Ensure library modules never import sibling module configurations in production code.
- Enforce wiring invariants automatically in `./gradlew check` via ArchUnit in `:integration`.

## Considered Options

- At most one explicit public `@Configuration(proxyBeanMethods = false)` **Module Configuration** class per library module, explicitly imported solely by the `:server` **Module Composition Root**, verified by ArchUnit.
- Broad root `@SpringBootApplication(scanBasePackages = "org.larpconnect.tayt")` classpath component scanning across all modules.
- Spring Boot `AutoConfiguration.imports` service-loader discovery across internal library modules.

## Decision Outcome

Chosen option: "At most one explicit public `@Configuration(proxyBeanMethods = false)` **Module Configuration** class per library module, explicitly imported solely by the `:server` **Module Composition Root**, verified by ArchUnit", because it makes module assembly explicit, fast, AOT-friendly, and statically verifiable while keeping library modules decoupled from sibling configurations.

- Each Spring-aware library module (starting with `:api` via `org.larpconnect.tayt.api.ApiModuleConfiguration`) exposes at most one public `@Configuration(proxyBeanMethods = false)` class at its module root package (`org.larpconnect.tayt.<module>`), reaching strictly downward into its own subpackages to instantiate and wire module beans via constructor parameters.
- Library modules do not use `@ComponentScan` across sibling packages and do not `@Import` sibling module `@Configuration` classes in production code.
- `:server` acts as the sole **Module Composition Root** (`org.larpconnect.tayt.server.ServerApplication`), explicitly importing each required library module's **Module Configuration** via `@Import(...)` alongside `:server`'s own runtime configuration and focused Spring Boot 4.2 modular starters.
- `:integration` enforces these boundaries via ArchUnit rules in `./gradlew check`.

### Consequences

- Good, because every bean contributed by a library module is traceable from a single explicit **Module Configuration** file without hidden classpath-scan side effects.
- Good, because disabling CGLIB `@Configuration` proxies (`proxyBeanMethods = false`) and broad scanning aligns with Spring Framework 7.1 / Spring Boot 4.2 "Thin Spring" and JDK 25 AOT practices.
- Good, because HTTP and unit slice tests in `:api` can import `ApiModuleConfiguration` directly without booting `:server` or unrelated sibling modules.
- Bad, because adding a new bean or library module requires an explicit `@Bean` (or `BeanRegistrar`) registration in that module's **Module Configuration** and an explicit `@Import` entry in `:server` rather than automatic discovery.

### Confirmation

- ArchUnit tests in `:integration` verify that each library module under `org.larpconnect.tayt.<module>` contains at most one public `@Configuration` class, that every `@Configuration` sets `proxyBeanMethods = false`, that library modules never `@Import` sibling module configurations, and that subpackages never reach upward into their parent package.
- `./gradlew check build` executes the `:integration` ArchUnit suite on every local check and CI run.

## Pros and Cons of the Options

### Explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** imported at `:server`

Each library module declares a single explicit `@Configuration(proxyBeanMethods = false)` class imported only by `:server`.

- Good, because bean ownership and dependency direction match the Gradle module DAG explicitly.
- Good, because slice tests load only the exact module configuration under test.
- Neutral, because programmatic `BeanRegistrar` wiring can also be composed cleanly inside a module's configuration when conditional registration is needed.
- Bad, because developers must register new beans explicitly instead of relying on `@Component` stereotypes alone.

### Broad `@ComponentScan("org.larpconnect.tayt")`

Place `@Component`, `@Service`, and `@RestController` stereotypes across modules and scan `org.larpconnect.tayt` from `:server`.

- Good, because adding a new Spring bean requires only a stereotype annotation.
- Bad, because any module on the classpath silently contributes beans to every application or test slice scanning the root prefix, eroding module encapsulation and slowing context startup.

### Internal `AutoConfiguration.imports` per module

Register each internal library module via `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.

- Good, because `:server` discovers modules automatically from its runtime classpath.
- Bad, because auto-configuration ordering and conditional magic obscure explicit application composition inside a single repository monolith.

## More Information

- Related change: `openspec/changes/bootstrap-serving-infrastructure/design.md`
- Related spec: `openspec/changes/bootstrap-serving-infrastructure/specs/healthcheck-api/spec.md`
- Related spec: `openspec/changes/bootstrap-serving-infrastructure/specs/serving-infrastructure/spec.md`
- Revisit trigger: If a second executable application (such as `:migration`) needs to compose a subset of library **Module Configuration** classes alongside `:server`.

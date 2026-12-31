# Skein (Tayt) Agent Instructions

This document establishes the binding execution constraints, architectural invariants, and development workflows for all AI agents operating on the tayt repository. All code modifications, module creations, and testing strategies must conform to these definitions.

## Agent Workspace and State Trackers

Agents must maintain operational state, skill definitions, and execution logs within the `.agents` root directory.

* **`.agents/skills/`**: Storage for specific functional capabilities. 
* **`.agents/logs/`**: Structured markdown execution logs where agents record step-by-step reasoning, static analysis outcomes, and architectural assessment findings during a task.

## Lingua-Franca and API Contracts

* **JSON Definition**: The universal payload communication format across all application layers (API, Queue, and Internal State) is JSON. Other formats may be supported, but they should always include JSON as an option and be able to be specified in JSON.
* **Spec-First Contract Definition**: No feature implementation may begin without establishing or updating the OpenAPI or AsyncAPI specification and behavioral cucumber tests as part of the same work where the code is written. The OpenAPI/AsyncAPI spec dictates the exact structural shape of payload objects.

## Dependency Management and Library Ecosystem

* **Version Upgradability**: Always declare and utilize the most recent stable versions for all third-party libraries. Centralize versions inside the single `gradle/libs.versions.toml` **Version Catalog** feeding `build-logic` and `:parent`, with `:bom` constraining all local Java modules (see [ADR-0003](adr/0003-centralize-versions-in-catalog-and-platforms.md)). 
* **Ecosystem Preferences**: Maximize usage of standard utility and performance libraries. Do not reinvent core utilities; leverage the following preferentially:
    * **mug**: For clean, modern Java extensions and pattern matching.
    * **Spring**: For dependency injection / inversion of control, the HTTP layer, persistence, etc.
    * **Caffeine**: For high-performance, in-memory caching strategies.
    * **Google Guava**: For advanced collections, graph structures, and primitives.
    * **Jackson**: For JSON parsing and serialization configurations.
    * **SLF4J** and **Logback**: For logging
    * **AssertJ**: Use this for assertions in preference to the built-in JUnit assertion framework.
    * **JUnit** (Jupiter): For unit testing
    * **Mockito**: For unit testing with mocks and stubs
    * **Testcontainers**: For integration testing against a live database.
    * **Apache Commons**: For utilities not covered by any of the above.

For our purposes here the ecosystem preferences are _ordered_, meaning that if a problem can be solved with a higher item, use it in preference to the lower item. So if, for example, a utility exists in both `mug` and `guava` then prefer the `mug` version.

## Code Architecture and Quality Constraints

Agents must ensure the codebase remains a clean, highly trackable Directed Acyclic Graph (DAG) using Java 25 LTS, Spring Boot 4.x, and Hibernate.

### Structural Topology
* **Twelve-Module Gradle Layout**: The repository uses the twelve-module acyclic layout (`build-logic`, `:parent`, `:bom`, `:api`, `:common`, `:domain`, `:persistence`, `:messaging`, `:app`, `:test`, `:integration`, `:frontend`) rooted at `:app`, with `:integration` dedicated to integration and end-to-end tests (see [ADR-0002](adr/0002-multi-module-gradle-dag-layout.md)).
* **Strict DAG Enforcements**: Circular dependencies between packages or Gradle modules are absolutely forbidden.
* **Package-to-Module Parity**: Exactly one top-level package (`org.larpconnect.merkhet.<module>`) is allowed per Java Gradle module.
* **Spring Module Configuration**: Each library module exposes at most one explicit public `@Configuration` **Module Configuration** class with no cross-module `@Import` or broad component scanning (see [ADR-0001](adr/0001-explicit-spring-module-configuration.md)).
* **Application Composition**: Individual library modules must never import sibling module configurations in production code. 

### Code Quality Metrics
* **Class File Limit**: Maximum 500 Source Lines of Code (SLOC).
* **Function Limit**: Maximum 50 Source Lines of Code (SLOC).
* **Cyclomatic Complexity**: Strict maximum of 10 per method.
* **NPath Complexity**: Strict maximum of 200 per method.
* **Line Length**: Hard wrapping at 100 characters following Google Java Formatting standards. This is enforced by Spotless.

### Behavioral Isolation (IOSP-Lite)
* **Logic vs. Integration Separation**: A function may either call other class functions OR it may contain internal execution logic and external calls (e.g., repository interactions, external service hits). It may never do both.
* **Pure Factory Isolation**: If a function instantiates objects via the `new` keyword, object creation must be the *only* operation that function performs.

## Dual-Layer Testing Strategy

No code modification is complete without hitting the project verification gates: a minimum of **85% line coverage** and **90% branch coverage** via JaCoCo, verified by Spotless, SpotBugs, ErrorProne, and Checkstyle.

### Layer 1: Unit Tests
* Must be colocated with the implementation module inside the `src/test` directory.
* Focus heavily on testing pure functions, isolated factories, mapping layers, and domain entities.

### Layer 2: Cucumber Integration Tests
* All integration and End-to-End (E2E) tests must live exclusively inside the `:integration` module, executing Cucumber feature suites against real infrastructure via **Testcontainers** (such as PostgreSQL and RabbitMQ).
* `:integration` may contain **ONLY**:
  1. Cucumber integration tests (usually involving **Testcontainers**), and
  2. ArchUnit restriction tests.
* **Testcontainers** (`org.testcontainers..`) must **NOT** be used outside the `:integration` module (including `:test` and all Layer 1 unit test suites).
* Integration tests must explicitly target the boundaries established by the Spring Boot 4.x asynchronous architecture using distinct Cucumber features:

1.  **API to Messaging Boundary**: Assert that incoming HTTP/REST requests hitting the Spring Boot API layer validate against the OpenAPI specification, serialize properly to JSON, and emit the expected message structures onto RabbitMQ / STOMP channels defined in the AsyncAPI contract.
2.  **Messaging to Persistence Boundary**: Assert that processing inbound RabbitMQ / STOMP messages through Spring Boot consumers and services persists the appropriate state modifications against a real Testcontainers PostgreSQL database.

### Versions

Always favor using the most recent versions of libraries and infrastructure that are available and in long-term-support.

This means:

* Java 25+
* Spring Boot 4.x
* PostgreSQL 18+
* RabbitMQ 4.3+
* JUnit (Jupiter) 6.1+

## Repository Portability and Path Invariants

* **Strict Relative Paths**: All paths and markdown links written inside any repository file
  (OpenSpec proposals, specs, designs, ADRs, documentation, comments, and code) MUST be relative
  paths (e.g., `../../../../adr/0001-*.md` or `adr/0001-*.md`).
* **Absolute Paths & `file`-Scheme URLs Banned in Repository Files**: Never write `file`-scheme
  URLs, Windows drive letters, or user/machine-specific absolute paths into any repository file.
  Clickable `file`-scheme links are strictly reserved for conversational chat output to the user,
  never for committed repository files.
* **Portable Examples**: Any path examples in documentation or skills must use generic placeholders
  (e.g., `<workspace>`, `<username>`, or relative paths).

## Code Quality Requirements

In addition to those enforced by linting tools and in addition to those found in the skills, the following should be strictly enforced:

1. `record` objects are strict data carriers and do not need factory methods.
2. Parameters, fields, and return types are non-null by default via `JSpecify` `@NullMarked` package annotations, enforced at compile time by Error Prone + NullAway in JSpecify mode. Unless explicitly annotated `@Nullable`, references should be considered not null and should not be tested for nullability.
3. Immutable objects and immutability contracts should be used whenever possible. This may involve using immutable collections from Guava and/or defensive copies, but it needs to be maintained throughout the system.

Because of the strict quality control gates, continuous refinement and improvement are absolutely required. Work on fixing these issues incrementally as you go or else you will be overwhelmed. This means you need to run the archunit tests, checkstyle, errorprone, etc as you work and not just leave them to the end. 

Remember:

- Prioritize engineering quality over diff size, but honor OpenSpec scope and approval guardrails.
- Never force a band-aid patch when a broader fix is clearly better—surface structural blockers
  for approval before modifying out-of-scope code. Subagents may execute delegated tasks within
  scope and must report out-of-scope refactors to the orchestrator.

## Build guidance

- Avoid using gradle with the `--no-daemon` flag unless you have a specific identified problem. The daemon should be running by default in almost all circumstances.
- You **may** sometimes need to use `--rerun-tasks` if the cache is stale, especially when dealing with nondeterminism, but this should not be your default: the default should be to run with the configuration cache and daemon in place.


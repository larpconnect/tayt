## Context

**Tayt** has an established Gradle `9.9.4` and Java 25 LTS build foundation (`initialize-gradle-build-foundation`) enforcing Spotless (`google-java-format` `2.0.0`), Checkstyle (`maxWarnings = 0` with `LineLength=100`, `FileLength=500`, `MethodLength=50`, `CyclomaticComplexity=10`, `NPathComplexity=200`), ErrorProne + NullAway (JSpecify **Null-Marked** mode), SpotBugs (`Effort.MAX`), and JaCoCo (`85%` line / `90%` branch minimums) across `:parent`, `:bom`, `:test`, `:common`, and `:server`. Currently `:server` is a non-functional bootstrap stub with no HTTP server, OpenAPI contract, reverse proxy, Docker Compose stack, or `:integration` harness.

Prior in-force repository ADRs reviewed before authoring this design:
- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`): All modules must apply `tayt-platform`, `tayt-library`, or `tayt-application` (inheriting `tayt-common`) without weakening static analysis or coverage thresholds.
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`): All external plugin and library versions must reside in `gradle/libs.versions.toml`, external BOMs/constraints in `:parent`, and internal module constraints in `:bom`.

Neither in-force ADR requires supersession; this design extends both cleanly while introducing durable architectural patterns for spec-first OpenAPI validation, dual-port edge/actuator routing, and Compose-backed `:integration` verification.

### C4 Architecture Views (Strict C4 Notation)

#### Level 2 — C4 Container Diagram (`Tayt` Bootstrap Serving Slice)

```mermaid
flowchart TB
  client["External Client or Uptime Monitor
[External System]
Polls public service availability"]

  cucumber["Cucumber + Testcontainers Runner
[External Test System: JUnit 6 / Cucumber 8.1 / Testcontainers 2.0]
Executes end-to-end acceptance checks and OpenAPI 3.1 wire validation"]

  subgraph taytSystem["Tayt [Software System]"]
    haproxy["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Single HTTP ingress; forwards public API routes, denies /actuator/*, and maps 502/503/504 to 500 DOWN JSON"]

    server["Tayt Server Application (server)
[Container: Java 25 LTS / Spring Boot 4.2.1]
Serves public OpenAPI endpoints on :8080 and isolated Actuator operational probes on :8081"]
  end

  client -->|"Requests health status [HTTP/1.1 GET /healthz, JSON]"| haproxy
  cucumber -->|"Verifies /healthz and /actuator/* blocking [HTTP/1.1, JSON]"| haproxy
  haproxy -->|"Forwards public API traffic [HTTP/1.1 :8080 GET /healthz, JSON]"| server
  haproxy -->|"Probes backend process liveness [HTTP/1.1 :8081 GET /actuator/health/liveness]"| server
```

#### Level 3 — C4 Component Diagram (`Tayt Server Application` Container)

```mermaid
flowchart TB
  haproxyEdge["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Forwards :8080 public traffic and probes :8081 liveness"]

  subgraph serverContainer["Tayt Server Application [Container: Java 25 LTS / Spring Boot 4.2.1]"]
    compRoot["ServerApplication (:server)
[Component: Spring Boot @SpringBootApplication]
Module Composition Root; imports ApiModuleConfiguration and configures :8080 / :8081"]

    apiConfig["ApiModuleConfiguration (:api)
[Component: Spring @Configuration(proxyBeanMethods = false)]
Explicitly registers :api HTTP and health-evaluation beans without broad scanning"]

    healthController["HealthzController (:api)
[Component: Spring MVC @RestController]
Handles GET /healthz on :8080 and maps outcome to HTTP 200 or 500 HealthResponse record"]

    healthEvaluator["DefaultHealthStatusEvaluator (:api)
[Component: Pure / Thin Adapter Service]
Evaluates composite health status and readiness availability into UP or DOWN"]

    springHealth["Spring Health & Availability Registry
[Component: Spring Boot HealthEndpoint / ApplicationAvailability]
Aggregates registered HealthContributors and ReadinessState / LivenessState"]

    actuatorMgmt["Internal Actuator Endpoints
[Component: Spring Boot Actuator Management Context (:8081)]
Serves /actuator/health/liveness and /actuator/health/readiness on internal port only"]

    commonBoot["Common Utilities (:common)
[Component: Java 25 Library]
Shared immutable utilities and logging conventions"]
  end

  haproxyEdge -->|"Forwards public health check [HTTP/1.1 :8080 GET /healthz]"| healthController
  haproxyEdge -->|"Executes liveness probe [HTTP/1.1 :8081 GET /actuator/health/liveness]"| actuatorMgmt
  compRoot -->|"Explicitly imports configuration"| apiConfig
  compRoot -->|"References shared foundation"| commonBoot
  apiConfig -->|"Registers controller bean"| healthController
  apiConfig -->|"Registers evaluator bean"| healthEvaluator
  healthController -->|"Queries current health outcome"| healthEvaluator
  healthEvaluator -->|"Reads composite health and readiness"| springHealth
  actuatorMgmt -->|"Exposes liveness and readiness groups"| springHealth
```

**Diagram Assumptions & Scope Notes:**
- Only the `haproxy` **Front Door Proxy** and `server` containers exist in this slice; PostgreSQL, RabbitMQ, Memcached, S3, and the **Static Web Tier** are deferred to future slices.
- Only `haproxy` publishes a host-reachable port (`8080` by default, or ephemeral port mapping under Testcontainers); `server` ports `8080` and `8081` remain private to the Docker Compose internal network.

## Goals / Non-Goals

**Goals:**
- Expand the Gradle module DAG to seven modules (`:parent`, `:bom`, `:test`, `:common`, `:api`, `:server`, `:integration`) honoring `ADR-0001` and `ADR-0002`.
- Define a canonical OpenAPI `3.1.0` JSON contract (`api/src/main/resources/openapi/openapi.json`) for `GET /healthz` returning `application/json` `200` `{"status": "UP"}` or `500` `{"status": "DOWN"}` with `additionalProperties: false`.
- Guarantee zero spec drift without code-generation boilerplate via two automated guards: a Spring MVC route-parity test and wire-level OpenAPI JSON Schema 2020-12 validation across `RestTestClient` and Cucumber HTTP calls.
- Implement `:server` on Spring Boot `4.2.1` and Java 25 virtual threads with explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** wiring, public API on `:8080`, and Spring Actuator **Liveness Probe** / **Readiness Probe** isolated on **Internal Management Port** `:8081`.
- Provide a self-contained `compose.yaml` (`haproxy:3.4.10-alpine3.25` + multi-stage Java 25 `:server` image) that serves `/healthz`, denies `/actuator/*` at the edge, and translates `502`/`503`/`504` backend unavailability to `500` `{"status": "DOWN"}` JSON.
- Verify architectural boundaries with ArchUnit and end-to-end Compose behavior with Cucumber + Testcontainers `ComposeContainer` inside `:integration` as part of `./gradlew check`.

**Non-Goals:**
- Standing up PostgreSQL, RabbitMQ, Memcached, SeaweedFS/S3, or the **Static Web Tier** (`caddy` / `web-static`).
- Adding OpenAPI code generation plugins (`openapi-generator`) or carving generated-code exclusions into `tayt-common`.
- Configuring TLS termination, rate limiting, or multi-node HAProxy clustering (deferred to production deployment work).
- Introducing domain endpoints beyond `GET /healthz`.

## Decisions

### 1. Seven-Module Dependency Topology and Verified Version Catalog Additions
- **Choice**: Add `:api` (`tayt-library`) and `:integration` (`tayt-library`) to `settings.gradle.kts` and `bom/build.gradle.kts`, and register the following verified stable coordinates in `gradle/libs.versions.toml` and `parent/build.gradle.kts`:

| Library / Image | Version | Role |
| --- | --- | --- |
| `org.springframework.boot:spring-boot-dependencies` | `4.2.1` | Spring Boot 4.2 BOM imported in `:parent` (`spring-boot-starter-webmvc`, `spring-boot-starter-actuator`, `spring-boot-health`, `spring-boot-starter-jackson`, `spring-boot-starter-webmvc-test`, `spring-boot-resttestclient`) |
| `com.networknt:json-schema-validator` | `3.0.9` | JSON Schema Draft 2020-12 validator for OpenAPI 3.1 wire validation |
| `io.cucumber:cucumber-bom` | `8.1.0` | Cucumber 8 BOM imported in `:parent` (`cucumber-java`, `cucumber-junit-platform-engine`, paired with `junit-platform-suite` from `junit-bom` `6.1.3`) |
| `org.testcontainers:testcontainers-bom` | `2.0.5` | Testcontainers 2 BOM imported in `:parent` (`testcontainers`, `testcontainers-junit-jupiter`; restricted strictly to `:integration`) |
| `com.tngtech.archunit:archunit-junit6` | `1.5.1` | Native JUnit 6 ArchUnit boundary verification in `:integration` |
| `haproxy` (Docker image) | `3.4.10-alpine3.25` | HAProxy 3.4 LTS **Front Door Proxy** container |
| `eclipse-temurin` (Docker images) | `25.0.5.1_2-jdk-noble` / `25.0.5.1_2-jre-noble` | Multi-stage JDK 25 build and non-root JRE 25 runtime containers |

  - Module DAG edges:
    - `:api` -> `:common`, `:parent` (`testImplementation` -> `:test`, `spring-boot-starter-webmvc-test`, `json-schema-validator`).
    - `:server` -> `:api`, `:common`, `:parent` (`spring-boot-starter-webmvc`, `spring-boot-starter-actuator`; `testImplementation` -> `:test`, `spring-boot-starter-webmvc-test`, `json-schema-validator`).
    - `:integration` -> `src/main/java` contains only `@NullMarked` `org.larpconnect.tayt.integration.package-info.java` (zero executable instructions, satisfying JaCoCo and keeping `:integration` purely test-scoped); `testImplementation` -> `:test`, `:common`, `:api`, `:server`, `cucumber-java`, `cucumber-junit-platform-engine`, `junit-platform-suite`, `testcontainers`, `archunit-junit6`, `json-schema-validator`.
- **Rationale**: Preserves `ADR-0001` and `ADR-0002` with zero modifications or exemptions in `tayt-common.gradle.kts`, uses focused Spring Boot 4.2 modular starters instead of umbrella starters, and keeps `org.testcontainers..` strictly quarantined inside `:integration`.
- **Alternatives considered**:
  - *Keeping `/healthz` inside `:server` without `:api`*: Delays validating the `:server` -> `:api` **Module Configuration** boundary and OpenAPI contract harness that every upcoming API slice depends on.
  - *Creating a separate `tayt-integration` convention plugin*: Unnecessary because `tayt-library` already runs Checkstyle, ErrorProne/NullAway, SpotBugs, Spotless, and JUnit Platform on `:integration/src/test/java` while JaCoCo passes cleanly on an instruction-empty `package-info.java` main source set.

### 2. Spec-First OpenAPI 3.1 Contract with Native Java 25 Records and Dual Drift Guards
- **Choice**: Author the canonical OpenAPI `3.1.0` contract in JSON (`api/src/main/resources/openapi/openapi.json`) per the repository's JSON lingua-franca rule, model payloads as native `@NullMarked` Java 25 `record` and `enum` types (`HealthResponse(HealthStatus status)` where `HealthStatus` is `UP` | `DOWN`), and enforce contract fidelity via two automated test guards:
  1. **Route-Parity Guard (`OpenApiRouteParityTest` in `:api`)**: Loads `openapi.json` and compares its declared `(path, HTTP method)` operations against Spring MVC's `RequestMappingHandlerMapping` handler methods (filtering framework error handlers), failing if any OpenAPI route is unimplemented or any undocumented Spring route is exposed.
  2. **OpenAPI Wire Validator (`OpenApiContractValidator`)**: Parses `openapi.json` with Jackson and compiles each operation/status response schema with `com.networknt:json-schema-validator` (Draft 2020-12). Every HTTP exchange in `:api` slice tests and `:integration` Cucumber scenarios passes `(method, path, statusCode, contentType, body)` through the validator, asserting that the operation exists, the status code is documented, the `Content-Type` matches `application/json`, and the JSON payload conforms to the closed (`additionalProperties: false`) schema for that status code.
- **Rationale**: Eliminates mutable/nullable generated DTOs and build-logic exclusions required by `openapi-generator`, while catching strictly *more* runtime contract drift than compile-time interface generation (including undocumented Spring endpoints, wrong HTTP status-to-schema pairings, and drift in HAProxy's static `500` fallback response).
- **Alternatives considered**:
  - *`openapi-generator` Gradle plugin*: Emits code violating NullAway, Checkstyle, SpotBugs, and JaCoCo 90% branch rules unless `build/generated` is excluded across `tayt-common`, and still cannot validate HAProxy's `500` fallback or status-code mismatches.
  - *Atlassian `swagger-request-validator`*: Historically coupled to Swagger Parser / OpenAPI 3.0 semantics, whereas NetworkNT `json-schema-validator` `3.0.9` natively validates OpenAPI 3.1 / JSON Schema 2020-12 dialects with minimal transitive footprint.

### 3. Thin Spring Explicit Module Wiring and IOSP-Lite Health Evaluation
- **Choice**:
  - `:api` exposes a single public `@Configuration(proxyBeanMethods = false)` class `org.larpconnect.tayt.api.ApiModuleConfiguration` (reaching downward only into `org.larpconnect.tayt.api.health`) that explicitly registers `HealthStatusEvaluator` (`DefaultHealthStatusEvaluator`) and `HealthzController` without `@ComponentScan` sprawl.
  - `:server` defines `org.larpconnect.tayt.server.ServerApplication` (`@SpringBootApplication` scoped to explicit `@Import(ApiModuleConfiguration.class)` and `:server`'s own internal health/config beans, with `spring.threads.virtual.enabled=true`).
  - `DefaultHealthStatusEvaluator` follows **IOSP-Lite**: pure decision logic maps `(Status compositeStatus, ReadinessState readinessState)` -> `HealthStatus` (`UP` only when `Status.UP.equals(compositeStatus)` and `ReadinessState.ACCEPTING_TRAFFIC == readinessState`, otherwise `DOWN`), cleanly separated from the thin adapter reading Spring Boot's `HealthContributorRegistry` / `HealthEndpoint` and `ApplicationAvailability`, and from **Pure Factory Isolation** methods constructing non-record objects.
  - To support deterministic end-to-end `500` health degradation testing in containers (and graceful operator node draining) without adding undocumented public HTTP endpoints, `:server` registers a `DrainFileHealthIndicator` checking a configurable sentinel path (`tayt.health.drain-file`, defaulting to `/tmp/tayt-drain`): when the file is absent it reports `Health.up()`, and when present it reports `Health.outOfService()`. Because this indicator participates in the readiness/default health contributors—not the `livenessState` probe—creating `/tmp/tayt-drain` inside the `server` container keeps `:8081/actuator/health/liveness` `UP` while causing `:8080/healthz` to return `500` `{"status": "DOWN"}`.
- **Rationale**: Honors `AGENTS.md`, `tayt-spring`, `tayt-java`, and `tayt-iosp` (no upward package reach, `Default<Interface>` naming, `@Configuration(proxyBeanMethods = false)`, zero mocks needed for pure decision unit tests, and zero public test backdoors).
- **Alternatives considered**:
  - *Test-only HTTP toggle endpoint on `:8080`*: Would either pollute `openapi.json` with test backdoors or fail the route-parity test, and risks accidental exposure.
  - *Static `/healthz` controller returning hardcoded `200`*: Violates the requirement that `/healthz` be a real healthcheck reflecting actual server health and readiness.

### 4. Dual-Port Server Isolation and HAProxy Front Door Proxy `500` JSON Fallback
- **Choice**:
  - Configure `:server` with `server.port=8080` for public API routes and `management.server.port=8081` (**Internal Management Port**) with `management.endpoints.web.exposure.include=health` and `management.endpoint.health.probes.enabled=true` (exposing `/actuator/health/liveness` and `/actuator/health/readiness` only on `:8081`).
  - Configure `haproxy` (`docker/haproxy/haproxy.cfg`) to:
    1. Listen on `:8080` inside the Compose network (published to the host/Testcontainers).
    2. Deny any request whose path matches `/actuator` or starts with `/actuator/` (`http-request deny deny_status 403 if { path /actuator } || { path_beg /actuator/ }`).
    3. Forward public requests to `server:8080` while polling `GET /actuator/health/liveness` on `server:8081` (`check port 8081`).
    4. Guarantee an OpenAPI-conformant `500` `application/json` `{"status":"DOWN"}` response whenever `server` is booting, stopped, or unreachable by short-circuiting when no backend servers are up (`http-request return status 500 content-type "application/json" string '{"status":"DOWN"}' if { nbsrv(tayt_backend) eq 0 }`) and rewriting any in-flight `502`/`503`/`504` proxy error responses via `http-error` (`content-type "application/json" string '{"status":"DOWN"}'`) paired with `http-after-response set-status 500 if { status 502 503 504 }`.
- **Rationale**: Probing liveness on `:8081` instead of `/healthz` on `:8080` prevents HAProxy from marking a live-but-unhealthy JVM down with an HTML `503`, allowing `:server`'s own `500` `{"status": "DOWN"}` JSON to reach callers; meanwhile, HAProxy's `nbsrv` + `http-error`/`http-after-response` rules guarantee the exact same `500` `{"status": "DOWN"}` JSON contract when `:server` is completely unreachable, with zero HAProxy `errorfile` status-mismatch warnings.
- **Alternatives considered**:
  - *HAProxy probing `:8080/healthz` with default error pages*: Would cause HAProxy to emit `503 Service Unavailable` HTML whenever `/healthz` degrades, violating both the HTTP `500` requirement and the OpenAPI JSON contract.
  - *Exposing Spring Actuator on `:8080` and relying solely on HAProxy path blocking*: Defense-in-depth is stronger when `:server` never binds Actuator onto `:8080` in the first place.

### 5. Self-Contained Multi-Stage Docker Build and `:integration` Compose + ArchUnit Suite
- **Choice**:
  - Create root `compose.yaml`, `.dockerignore`, `docker/haproxy/` (`Dockerfile` + `haproxy.cfg`), and multi-stage `docker/server/Dockerfile`:
    - Build stage (`eclipse-temurin:25.0.5.1_2-jdk-noble`): copies Gradle wrapper, catalog, `build-logic`, and only runtime-relevant module sources (`parent`, `bom`, `common`, `api`, `server`, `config` — excluding `integration/`, `openspec/`, `.git/` via `.dockerignore` for layer-cache stability) and builds `:server:installDist -x check`.
    - Runtime stage (`eclipse-temurin:25.0.5.1_2-jre-noble`): runs as an unprivileged user launching `:server` with `--enable-preview`.
  - In `:integration`:
    1. **ArchUnit tests** (`ArchitectureIntegrationTest`): enforce **Package-to-Module Parity**, downward/outward-only package dependencies (no upward reach or cycles), single `@Configuration(proxyBeanMethods = false)` **Module Configuration** in library modules with no sibling `@Import`, zero `org.testcontainers..` references outside `org.larpconnect.tayt.integration..`, and `:integration` containing only ArchUnit and Cucumber test classes.
    2. **Cucumber + Testcontainers suite** (`ServingInfrastructureIntegrationTest` via `@Suite` / `@IncludeEngines("cucumber")` + `ComposeContainer` pointing at `../compose.yaml` with `.withBuild(true)`): executes Gherkin scenarios verifying:
       - `GET /healthz` returns `200` `{"status": "UP"}` once healthy (validated against `openapi.json`).
       - Creating `/tmp/tayt-drain` in `server` causes `GET /healthz` through `haproxy` to return `500` `{"status": "DOWN"}` (validated against `openapi.json`), and removing it restores `200` `{"status": "UP"}`.
       - Stopping/pausing connectivity to `server` causes `haproxy` itself to return `500` `{"status": "DOWN"}` (validated against `openapi.json`), and restoring `server` recovers `200` `{"status": "UP"}`.
       - `GET /actuator/health/liveness` through `haproxy` is denied (`403`) at the edge.
- **Rationale**: Using the exact root `compose.yaml` in Testcontainers `ComposeContainer` guarantees zero divergence between `docker compose up --build` and automated CI acceptance testing in `./gradlew check build`.
- **Alternatives considered**:
  - *Requiring `./gradlew :server:installDist` before `docker compose up`*: Breaks standalone `docker compose up --build` from a fresh checkout.
  - *Testcontainers `GenericContainer` DSL instead of `ComposeContainer`*: Re-implements `compose.yaml` networking in Java test code, leaving `compose.yaml` itself untested in CI.

## Risks / Trade-offs

- **[Multi-stage Gradle build inside Docker increases cold `:integration:test` runtime]** -> Mitigate with strict `.dockerignore` and ordered `COPY` layers in `docker/server/Dockerfile` (copying wrapper, `gradle/libs.versions.toml`, `build-logic`, and `build.gradle.kts` files before `src/` so dependency downloads cache across source edits, and excluding `integration/` so acceptance-test edits never rebuild the `server` image).
- **[Java `record` synthetic `equals`/`hashCode` branches vs. 90% JaCoCo branch threshold]** -> Mitigate by including complete value-equality branch tests in `:api` and `:server` unit suites and keeping `:integration/src/main/java` limited to `package-info.java`.
- **[Container lifecycle interference across Cucumber scenarios]** -> Mitigate by sharing one `ComposeContainer` fixture with deterministic teardown/recovery hooks (`@After`) that clear `/tmp/tayt-drain`, ensure `server` is running, and await `200` `{"status": "UP"}` before scenarios requiring a healthy baseline.
- **[Upward package dependency violations (`x.y` -> `x`)]** -> Mitigate by keeping entry-point classes (`ApiModuleConfiguration`, `ServerApplication`) at module root packages reaching strictly downward into subpackages (`api.health`, `server.health`), enforced automatically via ArchUnit.

## Migration Plan

1. Add new catalog entries and module registrations (`:api`, `:integration`) to `gradle/libs.versions.toml`, `settings.gradle.kts`, `parent/build.gradle.kts`, and `bom/build.gradle.kts`.
2. Land `:api` (`openapi.json`, `HealthStatus`, `HealthResponse`, `HealthStatusEvaluator`, `HealthzController`, `ApiModuleConfiguration`, route-parity test, and wire-validated slice tests) and replace `:server`'s bootstrap stub with the Spring Boot `4.2.1` **Module Composition Root**.
3. Land `compose.yaml`, `docker/server/Dockerfile`, `docker/haproxy/`, and `:integration` (ArchUnit + Cucumber/Testcontainers suites), then update `README.md`.
4. Verify end-to-end with `./gradlew check build`. Rollback, if ever needed prior to downstream slices, is a clean Git revert of the change commits and `docker compose down --rmi local`.

## Open Questions

None. In-force `ADR-0001` and `ADR-0002` remain valid without supersession; new durable architectural commitments from Decisions 2, 3, and 4 are captured for review in the `adr` stage.

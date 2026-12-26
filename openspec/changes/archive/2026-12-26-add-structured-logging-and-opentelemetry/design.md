## Context

**Tayt** (**Skein**) runs a ten-module Gradle `9.9.4` and Java `25` LTS architecture (`:parent`, `:bom`, `:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:frontend`, `:integration`) deployed as a four-container `compose.yaml` stack (`haproxy` **Front Door Proxy**, Caddy `frontend` **Static Web Tier**, `server` running pre-launch `:migration` before `exec`-ing Spring Boot `4.2.1` `:server`, and PostgreSQL `19.0` + PostGIS `3.7` `database`). Operational health probes are already isolated on `:8081` (**Internal Management Port** serving `/actuator/health/liveness` **Liveness Probe** and `/actuator/health/readiness` **Readiness Probe**), `/actuator/*` is denied with `403` at `haproxy`, and `.github/workflows/ci.yml` executes `:integration` Testcontainers `ComposeContainer` + Chromium scenarios on every push and pull request.

However, logging and telemetry correlation remain incomplete for Alpha operations:
- `:test` (`test/build.gradle.kts`) does not expose `ch.qos.logback:logback-classic` or a test Logback configuration, leaving non-Spring modules (`:common`, `:database`, `:test`) without an SLF4J provider during unit tests.
- `:server` has neither a `logback-spring.xml` configuration nor `logging.structured.*` settings, emitting multi-line unstructured plain-text logs to container stdout.
- No OpenTelemetry or Micrometer Tracing bridge is wired in `:server`, and HTTP responses from `/healthz` and `/api/auth/*` emit no **Correlation ID** linking sanitized API responses or RFC 9457 `ProblemDetail` errors back to server log lines.

All eleven in-force repository ADRs were reviewed prior to authoring this design (all `accepted`, none superseded):
- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md`: Enforces Spotless, Checkstyle (`500` file SLOC, `50` method SLOC, `10` cyclomatic complexity, `200` NPath complexity, `maxWarnings = 0`), ErrorProne + NullAway (**Null-Marked** JSpecify mode), SpotBugs (`Effort.MAX`), and JaCoCo (`85%` line / `90%` branch).
- `adr/0002-centralize-versions-in-catalog-and-platforms.md`: Centralizes all external coordinates in `gradle/libs.versions.toml` (**Version Catalog**) constrained via `:parent` and `:bom` (**Java Platform**s).
- `adr/0003-explicit-spring-module-configuration.md`: Confines each library module (`:api`, `:database`) to at most one explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** with zero component scanning and zero sibling `@Import`, assembled at `:server` (**Module Composition Root**).
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md`: Enforces bidirectional parity and JSON Schema `2020-12` wire validation (including declared response headers via `OpenApiHeaderValidator`) against `api/src/main/resources/openapi/openapi.json`.
- `adr/0005-standalone-spring-free-flyway-migration-cli.md`: Runs Spring-free `:migration` (`migration/src/main/resources/logback.xml`) in `docker/server/entrypoint.sh` prior to scrubbing migration credentials and `exec`-ing `:server`.
- `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` and `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md`: Isolate `tayt`, `tayt_admin`, and RLS-scoped `tayt_user` database access.
- `adr/0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md` and `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md`: Enforce `:frontend` `openapi-typescript` contract drift checks (`frontend/src/api/openapi-schema.d.ts`) against `openapi.json` and HAProxy split routing (`/healthz`, `/api`, `/api/*` -> `server:8080`, `:8081` probe checks, synthetic offline `500` `{"status": "DOWN"}` fallback).
- `adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md` and `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md`: Define `/api/auth/*` BFF OIDC endpoints, `OidcHttpClientFactory` `RestClient` adapters, and UUIDv7/UUIDv4 identifier boundaries.

### C4 Architecture Views (Strict C4 Notation)

#### Level 2 — C4 Container Diagram (`Tayt` Structured Logging and In-Process OpenTelemetry Correlation Slice)

```mermaid
flowchart TB
  operator["Platform Operator or External Client
[Person / External Caller]
Queries /healthz and /api/auth/* (optionally supplying W3C traceparent) and correlates X-Trace-Id headers with server stdout JSON logs"]

  cucumberRunner["Cucumber + Testcontainers Runner (:integration)
[External Test System: JUnit 6 / Cucumber 8.1 / Testcontainers 2.0]
Verifies X-Trace-Id headers, W3C traceparent continuation, :8081 probes, and ECS JSON stdout logs from server"]

  oidcStub["Hermetic OIDC Provider Stub
[External Test Container on tayt-internal]
Receives outbound RestClient OIDC discovery, token, and JWKS calls during :integration"]

  subgraph taytSystem["Tayt [Software System]"]
    haproxy["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Published on :8080; blocks /actuator/* (403), forwards traceparent & X-Trace-Id on /healthz and /api/*, probes server:8081, and synthesizes offline 500 JSON"]

    frontendStatic["Static Web Tier (frontend)
[Container: Caddy 2.11 Alpine, non-root & read-only]
Serves compiled SolidJS App synchronized with openapi.json X-Trace-Id header types"]

    serverContainer["Tayt Application Container (server)
[Container: Java 25 LTS Runtime Image]
Runs Spring-free :migration (plain-text logback.xml), scrubs migration env, and execs Spring Boot 4.2.1 :server emitting single-line ECS JSON logs with traceId & spanId to stdout"]

    database["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 + PostGIS 3.7]
Serves dual HikariCP pools (tayt_admin and RLS-enforced tayt_user)"]
  end

  operator -->|"GET /healthz, /api/auth/* (optional traceparent) -> receives X-Trace-Id [HTTP :8080]"| haproxy
  haproxy -->|"Forwards /, /assets/*, /manifest.webmanifest [HTTP :8080]"| frontendStatic
  haproxy -->|"Forwards /healthz, /api/auth/* + traceparent; probes /actuator/health/liveness [HTTP :8080 / :8081]"| serverContainer
  serverContainer -->|"Dual-pool SQL & health probes [JDBC :5432]"| database
  serverContainer -.->|"Outbound OIDC RestClient calls (no traceparent/tracestate leaked) [HTTP(S)]"| oidcStub
  cucumberRunner -->|"Asserts HTTP headers, :8081 probes, and Docker stdout ECS JSON lines [HTTP & Docker API]"| haproxy
  cucumberRunner -->|"Reads server container stdout log stream [Testcontainers Docker API]"| serverContainer
```

- **Boundaries**: `compose.yaml` remains a four-container topology (`haproxy`, `frontend`, `server`, `database`) with zero external OTLP collector containers required for Alpha startup or CI execution.
- **Responsibilities**: `:server` generates or continues W3C OpenTelemetry traces in-process, injects `traceId` and `spanId` into SLF4J MDC, echoes `X-Trace-Id` on HTTP responses, and writes single-line ECS JSON records to stdout; `haproxy` forwards headers transparently while continuing to synthesize offline `500` `{"status": "DOWN"}` responses when `:server` is unreachable.
- **Key Relationships**: `:integration` drives HTTP requests through `haproxy:8080` and inspects the `server` container's stdout stream via Testcontainers to prove end-to-end **Correlation ID** parity between HTTP `X-Trace-Id` headers and ECS JSON log lines.
- **Assumptions**: Container log collectors in Alpha scrape `server` container stdout directly, so in-JVM OTLP network exporters remain disabled by default until an operator explicitly enables an external OTLP endpoint.

#### Level 3 — C4 Component Diagram (`:test`, `:api`, and `:server` Logging & OpenTelemetry Seam)

```mermaid
flowchart TB
  subgraph testModule[":test Module (Test Classpath Only)"]
    testLogback["logback-test.xml & logback-classic (api)
[Component: Shared Test Logback Configuration]
Takes precedence over logback-spring.xml in all module test JVMs; outputs plain-text lines with optional MDC [traceId-spanId], [traceId], or [spanId]"]
  end

  subgraph serverJvm["Runtime Server Process (:server — Spring Boot 4.2.1 on Java 25 Virtual Threads)"]
    obsFilter["ServerHttpObservationFilter & OpenTelemetry Bridge
[Component: spring-boot-starter-opentelemetry]
Consumes W3C traceparent only (trace-id-ratio 1.0, baggage off, OTLP trace/metric/log export off) and populates SLF4J MDC traceId & spanId"]

    subgraph apiModule[":api Module (org.larpconnect.tayt.api — OTel-Free)"]
      traceFilter["ApiTraceIdFilter
[Component: OncePerRequestFilter in ApiModuleConfiguration]
Reads SLF4J MDC traceId, validates non-zero \A[0-9a-f]{32}\z format, and sets X-Trace-Id on normal, error, and finally-completed HTTP responses"]

      controllers["HealthzController, AuthController & ApiExceptionHandler
[Component: Spring MVC Controllers & RFC 9457 Advice]
Emit structured SLF4J logs inside active MDC trace scope and return OpenAPI-governed responses"]
    end

    subgraph serverModule[":server Module (org.larpconnect.tayt.server)"]
      contextProp["ContextPropagatingTaskDecorator
[Component: Auto-Configured Spring TaskDecorator]
Registered automatically via spring.task.execution.propagate-context=true; propagates Observation & SLF4J MDC traceId/spanId across AsyncTaskExecutor threads"]

      oidcClients["OidcDiscoveryClient, GoogleOidcClient & OidcIdTokenVerifier
[Component: Isolated RestClient Adapters via OidcHttpClientFactory]
Build standalone hardened RestClient instances and non-propagating async cache loads so caller traceparent/tracestate never leak to external IdPs"]

      ecsLogback["logback-spring.xml & StructuredLogEncoder (ecs)
[Component: Production Logback Console Appender]
Imports structured-console-appender.xml; serializes single-line ECS JSON with service.name, @timestamp, non-blank ecs.version, log.*, process.*, error.*, fluent key-values, and MDC traceId/spanId"]
    end
  end

  obsFilter -->|"Populates & cleans SLF4J MDC {traceId, spanId}"| traceFilter
  traceFilter -->|"Wraps controller & error dispatch"| controllers
  controllers -->|"Logs via SLF4J"| ecsLogback
  contextProp -->|"Transfers MDC & trace context to async tasks"| ecsLogback
  oidcClients -->|"Emits isolated outbound IdP calls & logs"| ecsLogback
  testLogback -.->|"Overrides ecsLogback when :test is on testRuntimeClasspath"| ecsLogback
```

- **Boundaries**: `:api` depends only on `org.slf4j.MDC` (already transitive from `:common`) and never imports `io.opentelemetry..` or `io.micrometer.tracing..`; all OpenTelemetry SDK and Micrometer Tracing dependencies remain confined to `:server`.
- **Responsibilities**: `ServerHttpObservationFilter` manages span lifecycle and MDC population at high filter precedence; `ApiTraceIdFilter` echoes validated `MDC.get("traceId")` into `X-Trace-Id`; `logback-spring.xml` encodes production stdout as ECS JSON while `logback-test.xml` keeps unit/integration test output plain text.
- **Key Relationships**: `OidcHttpClientFactory` creates standalone hardened `RestClient` instances (preserving timeouts, redirect blocking, response-size cap, and `InetAddressFilter` SSRF guardrails) without attaching Spring's observation interceptor, preventing untrusted caller `traceparent`/`tracestate` headers from leaking across external identity-provider trust boundaries.
- **Assumptions**: `:migration` remains strictly Spring-free (`ADR-0005`) and continues using `migration/src/main/resources/logback.xml` during pre-launch schema execution.

#### Dynamic View — Request Trace Continuation, `X-Trace-Id` Emission, and ECS JSON Logging

```mermaid
sequenceDiagram
  actor Caller as Operator / Integration Client
  participant Edge as HAProxy (:8080)
  participant Obs as ServerHttpObservationFilter (OTel Bridge)
  participant TraceHdr as ApiTraceIdFilter (:api)
  participant Handler as Controller / ApiExceptionHandler (:api)
  participant Logback as StructuredLogEncoder (ECS JSON stdout)

  Caller->>Edge: GET /api/auth/login/google (traceparent: 00-4bf9...4736-00f0...02b7-01)
  Edge->>Obs: Forward HTTP request + traceparent
  Obs->>Obs: Extract W3C traceId=4bf9...4736, start child spanId=a1b2...c3d4, put into SLF4J MDC
  Obs->>TraceHdr: filterChain.doFilter(request, response)
  TraceHdr->>TraceHdr: Read MDC.get("traceId"), verify non-zero \A[0-9a-f]{32}\z, set X-Trace-Id: 4bf9...4736
  TraceHdr->>Handler: filterChain.doFilter(request, response)
  Handler->>Logback: logger.warn(...) / logger.error(...)
  Logback-->>Logback: Emit single-line ECS JSON {"@timestamp":...,"service":{"name":"tayt-server"},"traceId":"4bf9...4736","spanId":"a1b2...c3d4",...}
  Handler-->>TraceHdr: ResponseEntity (e.g., 302 or 503 application/problem+json)
  TraceHdr-->>Obs: Ensure X-Trace-Id header present in finally block
  Obs->>Obs: Close span & clear SLF4J MDC {traceId, spanId}
  Obs-->>Edge: HTTP response + X-Trace-Id: 4bf9...4736
  Edge-->>Caller: HTTP response + X-Trace-Id: 4bf9...4736
```

## Goals / Non-Goals

**Goals:**
- Provide deterministic plain-text Logback console output across every module's test JVM via `:test` (`api(libs.logback.classic)` + `test/src/main/resources/logback-test.xml`), eliminating missing-SLF4J-provider warnings in `:common`, `:database`, and `:test` while rendering `[traceId-spanId]`, `[traceId]`, or `[spanId]` whenever SLF4J MDC contains trace metadata.
- Emit single-line Elastic Common Schema (`ecs`) structured JSON logs on `:server` production stdout using Spring Boot `4.2`'s native `StructuredLogEncoder` with zero third-party JSON log encoder JARs.
- Instrument `:server` in-process using Spring Boot `4.2`'s first-party `spring-boot-starter-opentelemetry` (`trace-id-ratio` `1.0` sampling, `open-telemetry` observation conventions, W3C-only inbound consumption, baggage disabled, auto-configured `ContextPropagatingTaskDecorator`, and isolated non-propagating external OIDC calls) while keeping all OTLP network exporters (tracing, metrics, logging) disabled by default.
- Expose OpenTelemetry's 32-character lowercase hexadecimal `traceId` as the unified **Correlation ID** via the `X-Trace-Id` HTTP response header across `/healthz` and `/api/auth/*`, governed inline by `#/components/schemas/TraceId` in `openapi.json` and synchronized with `:frontend`'s generated `openapi-schema.d.ts`.
- Verify distribution hygiene (`verifyNoTestLogbackInRuntimeDist`), module isolation via ArchUnit, and end-to-end ECS JSON container stdout correlation + `:8081` probe health via Cucumber in `:integration`.

**Non-Goals:**
- Deploying an OpenTelemetry Collector, Grafana LGTM, Jaeger, or Prometheus container in `compose.yaml` or enabling outbound OTLP network export by default in Alpha.
- Propagating caller W3C `traceparent`/`tracestate` headers to external OIDC identity providers or across shared async OIDC cache loads.
- Adding unstable `-alpha` OpenTelemetry Logback OTLP appenders (`io.opentelemetry.instrumentation:opentelemetry-logback-appender-*`) or attaching `-javaagent:opentelemetry-javaagent.jar` (which complicates JDK 25 Project Leyden AOT Cache invariance).
- Converting `:migration`'s standalone Spring-free CLI (`migration/src/main/resources/logback.xml`) to Spring Boot structured logging or modifying HAProxy's own raw access-log format.
- Introducing a second synthetic `X-Request-Id` UUID header separate from OpenTelemetry's W3C `traceId`.

## Decisions

### 1. Dual-Classpath Logback Separation (`logback-test.xml` in `:test` vs. `logback-spring.xml` + ECS `StructuredLogEncoder` in `:server`)

- **Choice**:
  - Promote BOM-managed `libs.logback.classic` to `api(libs.logback.classic)` in `test/build.gradle.kts` and add `test/src/main/resources/logback-test.xml` configured with a concise plain-text `PatternLayoutEncoder` stripping empty tokens and dangling hyphens:
    `%d{yyyy-MM-dd'T'HH:mm:ss.SSSXXX} %-5level [%thread] %replace(%replace(%replace([%X{traceId:-}-%X{spanId:-}] ){'^\[-\] ', ''}){'-\] ', '] '}){'^\[-', '['}%logger{36} - %msg%n`.
  - Add `server/src/main/resources/logback-spring.xml` delegating to Spring Boot's `org/springframework/boot/logging/logback/defaults.xml` and `org/springframework/boot/logging/logback/structured-console-appender.xml` on root `INFO`, paired with `logging.structured.format.console=ecs` in `server/src/main/resources/application.properties`.
  - Register a Configuration-Cache-safe `VerifyNoTestLogbackTask` (`verifyNoTestLogbackInRuntimeDist`) in `build-logic/src/main/kotlin/tayt-application.gradle.kts` wired into `check` that fails if any runtime distribution JAR lacks `lib/` contents or contains `logback-test.xml`.
- **Rationale**:
  - Both Logback's native initializer and Spring Boot's `LogbackLoggingSystem` check `logback-test.xml` ahead of `logback.xml` and `logback-spring.xml`. Because `:test` is wired exclusively via `testImplementation(project(":test"))` across modules and guarded by `verifyNoTestLogbackInRuntimeDist`, every JUnit/Cucumber test JVM automatically gets plain-text logs while `:server` loads `logback-spring.xml` and honors `CONSOLE_LOG_STRUCTURED_FORMAT=ecs` (`StructuredLogEncoder`).
  - Spring Boot `4.2`'s built-in `EcsStructuredLogFormatter` requires zero external dependencies, automatically populates `service.name` from `spring.application.name=tayt-server`, formats exceptions into single-line `error.type` / `error.message` / `error.stack_trace` JSON members, and merges every SLF4J `MDC` entry (`traceId`, `spanId`) and SLF4J 2.0 fluent `.addKeyValue(...)` pair into the JSON object.
  - Because `:test` names its resource `logback-test.xml` rather than `logback.xml`, `:migration`'s `migration/src/main/resources/logback.xml` remains uniquely addressable on `:migration`'s classpath (`FlywayMigrationExecutorTest` continues finding `/logback.xml`).
  - Dedicated unit tests in `:server` deterministically verify `logback-spring.xml` ECS JSON output by instantiating an isolated `ch.qos.logback.classic.LoggerContext` + `JoranConfigurator` writing to an in-memory `ByteArrayOutputStream` and asserting the parsed Jackson `JsonNode`.
- **Alternatives Considered**:
  - *Third-party `net.logstash.logback:logstash-logback-encoder`*: Rejected because Spring Boot `4.2` ships first-party `StructuredLogEncoder` (`ecs` / `logstash` / `gelf`) managed directly inside `spring-boot`, avoiding extra Jackson 2 vs. Jackson 3 (`tools.jackson`) classpath friction.
  - *Flat `logstash` format*: Rejected per operator preference for Elastic Common Schema (`ecs`), which includes `service.name` and nested `log.*` / `process.*` / `error.*` conventions out of the box.
  - *Relying solely on Spring profiles (`application-test.properties`) without `logback-test.xml`*: Rejected because non-Spring modules (`:common`, `:database`, `:migration`, `:test`) do not boot a Spring `Environment`, and `@SpringBootTest` suites without an explicit `test` profile would accidentally emit JSON in test output.

### 2. First-Party `spring-boot-starter-opentelemetry` In-Process Tracing with Quiet-by-Default OTLP Exporters and Isolated External OIDC Clients

- **Choice**:
  - Add `spring-boot-starter-opentelemetry` (`org.springframework.boot:spring-boot-starter-opentelemetry`) and `spring-boot-micrometer-tracing-test` (`org.springframework.boot:spring-boot-micrometer-tracing-test`, providing `@AutoConfigureTracing` without pulling in umbrella `spring-boot-starter-test`) to `gradle/libs.versions.toml` and `server/build.gradle.kts` (governed by `spring-boot-dependencies:4.2.1` in `:parent`).
  - Configure `server/src/main/resources/application.properties` with:
    - `management.observations.conventions=open-telemetry`
    - `management.opentelemetry.tracing.sampler=trace-id-ratio`
    - `management.tracing.sampling.probability=${TAYT_OTEL_SAMPLING_PROBABILITY:1.0}`
    - `management.tracing.propagation.consume=w3c`
    - `management.tracing.baggage.enabled=false`
    - `management.tracing.export.otlp.enabled=${TAYT_OTEL_TRACING_EXPORT_ENABLED:false}`
    - `management.otlp.metrics.export.enabled=${TAYT_OTEL_METRICS_EXPORT_ENABLED:false}`
    - `management.logging.export.otlp.enabled=${TAYT_OTEL_LOGGING_EXPORT_ENABLED:false}`
    - `spring.task.execution.propagate-context=true`
  - Rely on Spring Boot `4.2.1`'s auto-configured `ContextPropagatingTaskDecorator` (registered automatically by `TaskExecutorContextPropagationConfiguration` when `spring.task.execution.propagate-context=true`) rather than declaring a duplicate `@Bean` in `ServerApplication`.
  - Keep `OidcHttpClientFactory`, `OidcDiscoveryClient`, `GoogleOidcClient`, `OidcIdTokenVerifier`, and shared async `OidcCacheTickers` isolated and non-propagating so outbound HTTP calls to external OIDC identity providers do not forward caller `traceparent`/`tracestate` headers and shared cache loads do not inherit an individual caller's trace context.
- **Rationale**:
  - `spring-boot-starter-opentelemetry` bridges Micrometer Observation -> `micrometer-tracing-bridge-otel` -> OpenTelemetry SDK without runtime bytecode agents, keeping `:server` compatible with JDK 25 Project Leyden AOT Cache builds.
  - Explicitly disabling `management.logging.export.otlp.enabled` alongside tracing and metrics closes Boot `4.2.1`'s default-`true` OTLP log export gap. Setting `sampler=trace-id-ratio` ensures deterministic sampling independent of caller `-00` flags, `consume=w3c` eliminates unused `b3`/`b3_multi` header parsing surface, and `baggage.enabled=false` prevents arbitrary baggage propagation while OTel's `Slf4JEventListener` continues populating MDC `traceId`/`spanId`.
  - Outbound OIDC identity-provider endpoints cross an external trust boundary, so forwarding untrusted caller trace headers (or binding shared async discovery/JWKS cache loads to one caller's trace) is avoided cleanly.
- **Alternatives Considered**:
  - *OpenTelemetry Java Agent (`-javaagent:opentelemetry-javaagent.jar`)*: Rejected because bytecode instrumentation couples startup to agent/library version matrices and complicates JDK 25 AOT Cache invariance.
  - *Community `io.opentelemetry.instrumentation:opentelemetry-spring-boot-starter` and `opentelemetry-logback-appender-1.0`*: Rejected because they pull `-alpha` artifacts violating `AGENTS.md`'s stable-version rule and duplicate Spring Boot `4.2`'s native starter.
  - *Cloning Spring Boot's auto-configured `RestClient.Builder` for external OIDC calls*: Rejected after security review because `spring-boot-restclient` is absent from `:server`'s classpath and external IdP calls should not leak caller `traceparent`/`tracestate` headers.

### 3. OTel-Free `ApiTraceIdFilter` in `:api` and Inline Optional `X-Trace-Id` Referencing `#/components/schemas/TraceId`

- **Choice**:
  - Implement `@NullMarked` `ApiTraceIdFilter` (`extends OncePerRequestFilter`) in `org.larpconnect.tayt.api.web` (constructed via `ApiTraceIdFilter.create()` under **Pure Factory Isolation** and **IOSP-Lite**, registered as an explicit `@Bean` in `ApiModuleConfiguration`).
  - `ApiTraceIdFilter` overrides `shouldNotFilterErrorDispatch()` to return `false`, reads `MDC.get("traceId")`, verifies it matches `\A[0-9a-f]{32}\z` and is not all zeros, sets `response.setHeader("X-Trace-Id", traceId)` before `filterChain.doFilter(request, response)`, and invokes `ensureTraceIdHeader` inside a `finally` block so reset-and-throw paths preserve the header while uncommitted.
  - Define `#/components/schemas/TraceId` (`type: "string"`, `pattern: "^[0-9a-f]{32}$"`, `not: { const: "00000000000000000000000000000000" }`) in `api/src/main/resources/openapi/openapi.json` and declare `"X-Trace-Id"` inline with `"required": false` and `"schema": { "$ref": "#/components/schemas/TraceId" }` across all 16 response entries of `GET /healthz`, `GET /api/auth/session`, `GET /api/auth/login/google`, `GET /api/auth/callback/google`, and `POST /api/auth/logout`.
  - Regenerate `frontend/src/api/openapi-schema.d.ts` via `frontend/scripts/verify-openapi-types.mjs --write` so all 16 entries emit `"X-Trace-Id"?: components["schemas"]["TraceId"];` and `:frontend:check` passes with zero contract drift.
- **Rationale**:
  - Reading `org.slf4j.MDC` allows `ApiTraceIdFilter` to stay in `:api` completely independent of `io.opentelemetry..` and `io.micrometer.tracing..` (enforced by ArchUnit).
  - In `openapi-typescript 7.13.0`, header `$ref` entries omit `?` even when the target component specifies `required: false`. Inlining `required: false` with `schema.$ref` to `#/components/schemas/TraceId` preserves optionality in TypeScript, blocks all-zero trace IDs via JSON Schema `not.const`, keeps standalone `:api` `@WebMvcTest` slices clean, and keeps HAProxy offline synthetic `500` `{"status": "DOWN"}` responses schema-valid.
- **Alternatives Considered**:
  - *Reusable `#/components/headers/XTraceId` `$ref`*: Rejected because `openapi-typescript` generates non-optional `"X-Trace-Id": string` for `$ref` headers.
  - *Marking `X-Trace-Id` `required: true` on all responses including `500`*: Rejected because `healthcheck.feature` validates HAProxy's offline synthetic `500` `{"status": "DOWN"}` response against `openapi.json`.
  - *Maintaining a separate `X-Request-Id` UUID*: Rejected per user confirmation to avoid two competing correlation identifiers across HTTP headers and logs.

### 4. Container-Log Correlation Verification via Dedicated `ComposeServerLogInspector` in `:integration`

- **Choice**:
  - Add a focused `@NullMarked` helper `ComposeServerLogInspector` in `org.larpconnect.tayt.integration.cucumber` (leaving `ServingStackFixture.java` below Checkstyle's 500-line file limit) that parses `server` container stdout lines produced after `:migration` finishes using Jackson `JsonMapper`, retries transient inspection errors while polling up to the timeout deadline, and avoids printing raw secret values in assertion failure messages.
  - Add Cucumber scenarios (`observability.feature` + `ObservabilityStepDefinitions`) verifying:
    1. Requests to `/healthz` and `/api/auth/*` without `traceparent` return `X-Trace-Id` (`^[0-9a-f]{32}$`), while `:8081` `/actuator/health/liveness` and `/actuator/health/readiness` remain `200` behind HAProxy.
    2. Requests carrying a valid W3C `traceparent` (`00-<traceId>-<parentSpanId>-01`) echo that exact `<traceId>` in `X-Trace-Id` and produce a single-line ECS JSON record on `server` stdout containing `"@timestamp"`, non-blank `"ecs":{"version":...}`, `"service":{"name":"tayt-server"}`, `"traceId":"<traceId>"`, and a distinct 16-hex `"spanId"`.
    3. Every `:server` stdout line emitted after pre-launch `:migration` completes is valid single-line JSON with zero OTLP `ConnectException` / collector errors.
  - Extend `ArchitectureIntegrationTest` in `:integration` to assert that `:common`, `:api`, `:database`, and `:migration` do not depend on `io.opentelemetry..` or `io.micrometer.tracing..`.
- **Rationale**:
  - Isolating container-log parsing in `ComposeServerLogInspector` respects Checkstyle's 500-line file limit and **IOSP-Lite** separation while testing the exact production Docker image (`docker/server/Dockerfile`) where `:test` and `logback-test.xml` are absent.

## Risks / Trade-offs

- **[Risk] Pre-launch `:migration` writes plain-text lines to the same `server` container stdout before `exec`-ing `:server`** -> **Mitigation**: `docker/server/entrypoint.sh` runs `/opt/tayt/migration/bin/migration` synchronously before `exec /opt/tayt/server/bin/server`. `ComposeServerLogInspector` partitions pre-exec `org.larpconnect.tayt.migration` / Flyway plain-text lines from `:server`'s stdout stream and asserts 100% of `:server` lines from Spring Boot startup onward are valid single-line ECS JSON objects (and documents this two-phase container stdout lifecycle in `README.md`).
- **[Risk] `@SpringBootTest` disables Micrometer Tracing span/propagation auto-configuration by default in Spring Boot 4** -> **Mitigation**: Add focused `spring-boot-micrometer-tracing-test` to `:server` test dependencies and annotate `:server` tracing/correlation context tests with `@AutoConfigureTracing` while keeping OTLP exporters disabled.
- **[Risk] `ServingStackFixture.java` is near Checkstyle's 500-line maximum** -> **Mitigation**: Keep `ServingStackFixture` untouched beyond minimal accessors and place all Docker stdout retrieval, ECS JSON parsing, and correlation assertions inside `ComposeServerLogInspector`.
- **[Risk] Accidental secret or raw cookie/token leakage via MDC or structured JSON attributes** -> **Mitigation**: Populate MDC exclusively with W3C `traceId` and `spanId` (never session cookies, OAuth `code`/`state`/`nonce`, or database credentials), and assert absence of secret values in integration tests without printing secrets on failure. Note for beta hardening: `ApiExceptionHandler#handleUnexpectedException` logs raw exceptions (`error.message`/`error.stack_trace` in ECS stdout); protect production log sinks with appropriate access control and consider exception sanitization before beta launch.

## Migration Plan

1. **Build & Catalog Prerequisites**: Update `gradle/libs.versions.toml`, `build-logic/src/main/kotlin/tayt-application.gradle.kts` (`verifyNoTestLogbackInRuntimeDist`), `test/build.gradle.kts` (`api(libs.logback.classic)`), and `server/build.gradle.kts` (`spring-boot-starter-opentelemetry`, `spring-boot-micrometer-tracing-test`).
2. **Parallel Module Slices**:
   - `:test`: Add `test/src/main/resources/logback-test.xml` and plain-text / full+partial MDC / non-zero `TraceId` validator unit tests.
   - `:api` & `:frontend`: Add `#/components/schemas/TraceId` and inline optional `X-Trace-Id` headers to `openapi.json`, implement `ApiTraceIdFilter` + `ApiModuleConfiguration` bean + unit/slice tests, and regenerate `frontend/src/api/openapi-schema.d.ts`.
   - `:server`: Add `server/src/main/resources/logback-spring.xml` (`structured-console-appender.xml`), configure `logging.structured.format.console=ecs` and hardened quiet-by-default OpenTelemetry properties in `application.properties`, rely on auto-configured `ContextPropagatingTaskDecorator`, keep external OIDC `RestClient`s and shared async cache loads isolated, and add ECS JSON + `@AutoConfigureTracing` tests (including W3C-only consumption, non-leakage, and correlated `500`/`503` error logs).
3. **End-to-End Verification & Rollback**: Extend `:integration` ArchUnit rules and Cucumber Compose container-log correlation scenarios, update `README.md`, and verify `./gradlew spotlessCheck check build`. Rollback is trivial and stateless (zero database schema migrations; `X-Trace-Id` is an additive optional HTTP response header).

## Open Questions

- None. All eleven prior repository ADRs (`ADR-0001` through `ADR-0011`) remain in force without supersession. `ADR-0012` (`adr/0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md`) is `accepted` and reconciled with the hardened implementation.

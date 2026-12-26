---
status: "accepted"
date: 2026-12-26
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/business.md, glossary/technical.md), ADR-0002 through ADR-0005, ADR-0008, ADR-0010, and add-structured-logging-and-opentelemetry change
informed: All Tayt contributors and agents
---

# ADR-0012: Standardize on ECS Structured Server Logging, Plain-Text Test Logback, and Quiet-by-Default In-Process OpenTelemetry MDC Correlation

## Context and Problem Statement

As **Tayt** (**Skein**) prepares for Alpha operation behind the HAProxy **Front Door Proxy**, operators need machine-parseable production logs and a deterministic **Correlation ID** connecting HTTP responses (especially sanitized RFC 9457 `500` and `503` `ProblemDetail` errors) directly to backend diagnostic events. At the same time, developers and CI test suites across all Java modules (`:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:integration`) need readable plain-text console output without missing-SLF4J-provider warnings, `:api` and `:database` must remain decoupled from heavy telemetry SDKs, `:server` must preserve JDK 25 Project Leyden AOT Cache compatibility, and standalone four-container `compose.yaml` deployments must run cleanly with zero external OpenTelemetry Collector infrastructure or `-alpha` libraries.

How should **Tayt** structure logging across production and test classpaths, instrument OpenTelemetry traces, and propagate **Correlation ID** metadata across module and HTTP boundaries?

## Decision Drivers

- Emit single-line machine-parseable JSON logs on `:server` production stdout while keeping unit, slice, and integration test console logs human-readable plain text across every Java module.
- Rely exclusively on stable, BOM-managed first-party Spring Boot `4.2` and Logback capabilities without third-party JSON encoders (`logstash-logback-encoder`), unstable `-alpha` OpenTelemetry Logback appenders, or `-javaagent` bytecode manipulation that complicates JDK 25 AOT Cache invariance.
- Establish a single canonical **Correlation ID** across HTTP request/response headers and SLF4J MDC fields rather than maintaining competing request-UUID and trace-ID schemes.
- Keep `:common`, `:api`, `:database`, and `:migration` completely free of `io.opentelemetry..` and `io.micrometer.tracing..` dependencies (`ADR-0003`, `ADR-0005`) while maintaining OpenAPI `3.1` wire validation (`ADR-0004`) including HAProxy's offline synthetic `500` `{"status": "DOWN"}` fallback (`ADR-0008`).
- Ensure standalone Alpha and CI Compose stacks emit zero `ConnectException` noise when no OTLP collector is deployed, while allowing operators to enable OTLP export later via environment configuration.

## Considered Options

- Configure dual-classpath Logback (`api(libs.logback.classic)` + `logback-test.xml` plain text in `:test`; `logback-spring.xml` + Spring Boot `4.2` native `StructuredLogEncoder` Elastic Common Schema `ecs` JSON in `:server`), wire first-party `spring-boot-starter-opentelemetry` in `:server` (`trace-id-ratio` `1.0` sampling, `open-telemetry` observation conventions, W3C-only `consume`, baggage disabled, auto-configured `ContextPropagatingTaskDecorator`, isolated non-propagating external OIDC `RestClient`s, and all OTLP network exporters disabled by default), and echo SLF4J `MDC.get("traceId")` via an OTel-free `ApiTraceIdFilter` (inline optional `X-Trace-Id` referencing `#/components/schemas/TraceId` in `openapi.json`) in `:api`.
- Attach the OpenTelemetry Java Agent (`-javaagent:opentelemetry-javaagent.jar`) to `:server` at container runtime alongside `net.logstash.logback:logstash-logback-encoder` and a separate `X-Request-Id` UUID filter.
- Wire community `io.opentelemetry.instrumentation:opentelemetry-spring-boot-starter` and `opentelemetry-logback-appender-1.0` (`-alpha`) shipping logs, metrics, and traces over OTLP to a fifth collector container in `compose.yaml`.
- Use Spring profiles (`application-test.properties`) alone to toggle JSON versus plain-text logging without exposing `logback-classic` or `logback-test.xml` from `:test`.

## Decision Outcome

Chosen option: "Configure dual-classpath Logback (`api(libs.logback.classic)` + `logback-test.xml` plain text in `:test`; `logback-spring.xml` + Spring Boot `4.2` native `StructuredLogEncoder` Elastic Common Schema `ecs` JSON in `:server`), wire first-party `spring-boot-starter-opentelemetry` in `:server` (`trace-id-ratio` `1.0` sampling, `open-telemetry` observation conventions, W3C-only `consume`, baggage disabled, auto-configured `ContextPropagatingTaskDecorator`, isolated non-propagating external OIDC `RestClient`s, and all OTLP network exporters disabled by default), and echo SLF4J `MDC.get("traceId")` via an OTel-free `ApiTraceIdFilter` (inline optional `X-Trace-Id` referencing `#/components/schemas/TraceId` in `openapi.json`) in `:api`", because it satisfies every observability, module-isolation, trust-boundary, OpenAPI contract, and JDK 25 AOT Cache constraint using 100% stable BOM-managed Spring Boot `4.2` primitives.

- **Plain-Text Test Classpath (`:test`)**: `:test` exposes `ch.qos.logback:logback-classic` in `api` scope and packages `test/src/main/resources/logback-test.xml`. Because Logback and Spring Boot's `LogbackLoggingSystem` load `logback-test.xml` ahead of `logback.xml` and `logback-spring.xml` and `tayt-application`'s `verifyNoTestLogbackInRuntimeDist` check excludes `:test` resources from runtime distributions, all module test JVMs emit human-readable plain-text logs (including `[traceId-spanId]`, `[traceId]`, or `[spanId]` when MDC is populated) while `:migration` keeps its Spring-free `migration/src/main/resources/logback.xml`.
- **ECS Structured JSON Server Stdout (`:server`)**: `:server` configures `server/src/main/resources/logback-spring.xml` (importing Spring Boot's `structured-console-appender.xml`) and `logging.structured.format.console=ecs`, using Spring Boot `4.2`'s native `StructuredLogEncoder` to write single-line ECS JSON (`@timestamp`, non-blank `ecs.version`, `service.name`, `log.*`, `process.*`, structured `error.*`, SLF4J fluent key-values, and all SLF4J MDC fields) to stdout.
- **Quiet-by-Default In-Process OpenTelemetry (`:server`)**: `:server` depends on BOM-managed `org.springframework.boot:spring-boot-starter-opentelemetry` (and `spring-boot-micrometer-tracing-test` in test scope) configured with `management.observations.conventions=open-telemetry`, `management.opentelemetry.tracing.sampler=trace-id-ratio` (`1.0` default), W3C-only inbound consumption (`management.tracing.propagation.consume=w3c`), `management.tracing.baggage.enabled=false`, auto-configured `ContextPropagatingTaskDecorator` via `spring.task.execution.propagate-context=true`, and `management.tracing.export.otlp.enabled=false`, `management.otlp.metrics.export.enabled=false`, and `management.logging.export.otlp.enabled=false` by default. Outbound external OIDC `RestClient` instances remain isolated and non-propagating (and shared async OIDC cache loads do not inherit caller traces) so caller `traceparent`/`tracestate` headers never cross external identity-provider trust boundaries.
- **Unified W3C `traceId` Correlation ID & OTel-Free `:api` Seam**: OpenTelemetry's 32-character lowercase hexadecimal `traceId` serves as the sole **Correlation ID**. `:api` registers `ApiTraceIdFilter` in `ApiModuleConfiguration` reading `org.slf4j.MDC.get("traceId")` (zero OpenTelemetry or Micrometer Tracing imports in `:api`) to emit `X-Trace-Id`, declared inline across `openapi.json` responses with `required: false` and `schema.$ref: "#/components/schemas/TraceId"` (`pattern: "^[0-9a-f]{32}$"`, `not: { const: "00000000000000000000000000000000" }`) so `openapi-typescript` preserves optionality, non-traced `:api` slice tests stay clean, and HAProxy offline synthetic `500` `{"status": "DOWN"}` fallbacks remain valid.

### Consequences

- Good, because operators can match any `:server` HTTP response or sanitized `ProblemDetail` error (`X-Trace-Id`) directly to single-line ECS JSON container logs (`traceId`, `spanId`) and continue inbound W3C `traceparent` headers without running an OTLP collector in Alpha.
- Good, because every Java module's unit and integration test output stays clean plain text with zero missing-SLF4J-provider warnings, while `:common`, `:api`, `:database`, and `:migration` remain completely free of OpenTelemetry and Micrometer Tracing dependencies.
- Good, because avoiding `-javaagent` bytecode instrumentation and `-alpha` libraries preserves JDK 25 AOT Cache compatibility and strict version-stability guarantees.
- Good, because isolating external OIDC `RestClient` calls and disabling baggage plus non-W3C inbound header formats prevent trace-header leakage and untrusted propagation surface across external identity providers.
- Bad, because `server` container stdout carries a brief plain-text pre-launch phase from Spring-free `:migration` (`docker/server/entrypoint.sh`) before `exec`-ing `:server`'s ECS JSON stream, requiring log scrapers and integration inspectors to handle pre-exec migration lines cleanly.

### Confirmation

- `tayt-application` runs `verifyNoTestLogbackInRuntimeDist` as part of `check` to confirm runtime distributions (`:server:installDist`, `:migration:installDist`) contain zero `logback-test.xml` entries.
- ArchUnit tests in `:integration` verify that `:common`, `:api`, `:database`, and `:migration` do not depend on `io.opentelemetry..` or `io.micrometer.tracing..`.
- Unit and slice tests in `:test`, `:api`, and `:server` verify plain-text `logback-test.xml` formatting (full and partial MDC), isolated `logback-spring.xml` ECS JSON serialization, `ApiTraceIdFilter` `X-Trace-Id` emission/validation (including reset-and-throw `finally` reapplication), OpenAPI non-zero `TraceId` wire conformance, `@AutoConfigureTracing` async MDC propagation, W3C-only inbound consumption, non-leakage on outbound OIDC calls, and correlated `500`/`503` error logs.
- Cucumber scenarios in `:integration` verify `X-Trace-Id` headers, inbound W3C `traceparent` continuation through `haproxy`, healthy `:8081` probes, and matching single-line ECS JSON records on `server` container stdout with zero OTLP collector connection errors.

## Pros and Cons of the Options

### First-party Spring Boot 4.2 ECS structured logging + `logback-test.xml` in `:test` + quiet-by-default `spring-boot-starter-opentelemetry` + OTel-free MDC `X-Trace-Id` filter in `:api`

Combine Logback's `logback-test.xml` test-classpath precedence with Spring Boot `4.2`'s native `StructuredLogEncoder` (`ecs`), `spring-boot-starter-opentelemetry` (OTLP network export off by default), and SLF4J MDC `X-Trace-Id` echoing in `:api`.

- Good, because 100% of dependencies are stable and BOM-managed by `spring-boot-dependencies`, with zero external JSON log encoders or bytecode agents.
- Good, because `:api` stays OTel-free while `openapi.json` governs `X-Trace-Id` across both live `:server` responses and offline HAProxy synthetic `500` fallbacks.
- Bad, because `@SpringBootTest` suites verifying trace propagation in `:server` must explicitly add `@AutoConfigureTracing` (`spring-boot-micrometer-tracing-test`).

### OpenTelemetry Java Agent (`-javaagent`) + `logstash-logback-encoder` + separate `X-Request-Id`

Attach `opentelemetry-javaagent.jar` in `docker/server/`, encode logs with third-party `logstash-logback-encoder`, and generate a separate UUID `X-Request-Id`.

- Good, because `-javaagent` auto-instruments raw JDBC calls without Spring/Micrometer configuration.
- Bad, because runtime bytecode modification undermines JDK 25 AOT Cache class-image invariance, `logstash-logback-encoder` adds third-party Jackson dependency friction, and maintaining separate `X-Request-Id` and `traceId` identifiers splits operator correlation across two incompatible IDs.

### Community `opentelemetry-spring-boot-starter` + `-alpha` Logback OTLP appender + Compose Collector container

Ship logs, metrics, and traces over OTLP from inside the JVM to a dedicated collector container in `compose.yaml`.

- Good, because logs, traces, and metrics traverse OTLP directly from the JVM.
- Bad, because `opentelemetry-logback-appender-1.0` and transitive community starter modules use `-alpha` releases forbidden by repository dependency policy, and adding a fifth collector container bloats Alpha/CI Compose resource usage when stdout ECS JSON is already standard.

### Spring profile property switching alone (`application-test.properties`) without `:test` `logback-test.xml`

Toggle `logging.structured.format.console` via Spring test profiles instead of packaging `logback-test.xml` in `:test`.

- Good, because all logging settings live in `.properties` files for Spring tests.
- Bad, because non-Spring modules (`:common`, `:database`, `:migration`, `:test`) still lack a shared test Logback provider/config, and any `@SpringBootTest` forgetting `@ActiveProfiles("test")` emits raw JSON during test runs.

## More Information

- Related ADRs: `adr/0002-centralize-versions-in-catalog-and-platforms.md`, `adr/0003-explicit-spring-module-configuration.md`, `adr/0004-spec-first-openapi-with-dual-drift-guards.md`, `adr/0005-standalone-spring-free-flyway-migration-cli.md`, `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md`, `adr/0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md`
- Related change: `openspec/changes/add-structured-logging-and-opentelemetry/design.md`
- Related specs: `openspec/changes/add-structured-logging-and-opentelemetry/specs/observability-and-logging/spec.md`, `openspec/changes/add-structured-logging-and-opentelemetry/specs/serving-infrastructure/spec.md`
- Revisit trigger: When **Tayt** deploys an external OpenTelemetry Collector in staging/production (enabling `TAYT_OTEL_TRACING_EXPORT_ENABLED=true` / `OTEL_EXPORTER_OTLP_ENDPOINT` and evaluating JDBC `datasource-micrometer` span instrumentation or tail-based sampling).

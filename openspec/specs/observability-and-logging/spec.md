# observability-and-logging Specification

## Purpose
Defines plain-text Logback test console logging in `:test`, single-line Elastic Common Schema (`ecs`) structured JSON console logging in `:server`, quiet-by-default in-process OpenTelemetry tracing with async MDC context propagation and isolated external OIDC calls, and unified `X-Trace-Id` **Correlation ID** HTTP response header propagation via `:api` for **Tayt** (**Skein**).

## Requirements

### Requirement: Plain-text Logback console configuration across test suites via `:test`
The `:test` module SHALL expose `ch.qos.logback:logback-classic` in `api` scope and package `test/src/main/resources/logback-test.xml` so every Java module depending on `:test` (`:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, and `:integration`) emits human-readable plain-text console logs during unit, slice, and integration test execution without overriding production runtime Logback configurations.

#### Scenario: Non-Spring library module unit tests emit plain-text Logback output
- **GIVEN** a library module without Spring Boot starters (such as `:common` or `:database`) executes JUnit 6 unit tests with `testImplementation(project(":test"))`
- **WHEN** production or test code logs an `INFO` or `WARN` event through SLF4J `LoggerFactory`
- **THEN** SLF4J binds to Logback via `:test` without missing-provider warnings and formats the event as a single human-readable plain-text line rather than JSON

#### Scenario: Spring and server test JVMs render plain-text logs with MDC trace correlation when present
- **GIVEN** `:server` or `:api` executes JUnit tests with `test/src/main/resources/logback-test.xml` on the test classpath and SLF4J MDC populated with `traceId`, `spanId`, or either value alone
- **WHEN** a log event is formatted by the test console appender
- **THEN** the output remains plain text (not JSON) and includes the **Correlation ID** `[<traceId>-<spanId>]`, `[<traceId>]`, or `[<spanId>]` without dangling hyphens alongside timestamp, level, thread, logger, and message

#### Scenario: Production server and migration runtime distributions exclude test Logback overrides
- **GIVEN** `:server:installDist` and `:migration:installDist` assemble production runtime classpaths without `:test`
- **WHEN** `verifyNoTestLogbackInRuntimeDist` inspects the packaged JARs under `lib/`
- **THEN** `logback-test.xml` is absent from both runtime distributions, leaving `:migration` governed by `migration/src/main/resources/logback.xml` and `:server` governed by `server/src/main/resources/logback-spring.xml`

### Requirement: Elastic Common Schema structured JSON console logging in `:server`
The `:server` application SHALL configure Spring Boot `4.2` structured console logging in Elastic Common Schema (`ecs`) format via `server/src/main/resources/logback-spring.xml` (`structured-console-appender.xml` / `StructuredLogEncoder`) and `logging.structured.format.console: ecs` in `server/src/main/resources/application.yaml`, writing single-line JSON objects to standard output for every `:server` log event.

#### Scenario: Server emits single-line ECS JSON records with service metadata
- **GIVEN** `:server` runs with its production `logback-spring.xml` and `application.yaml` configuration
- **WHEN** `:server` logs an informational startup or operational event
- **THEN** standard output receives a single newline-delimited valid JSON object containing `@timestamp`, non-blank `ecs.version`, `service.name` equal to `"tayt-server"`, `log.level`, `log.logger`, `process.thread.name`, and `message`

#### Scenario: Server ECS JSON records include SLF4J MDC trace correlation and fluent key-value attributes
- **GIVEN** an active OpenTelemetry span populates SLF4J MDC with `traceId` and `spanId` during `:server` request processing
- **WHEN** application code logs an event (including SLF4J fluent `.addKeyValue(...)` attributes when supplied)
- **THEN** the resulting single-line ECS JSON object includes `"traceId"` and `"spanId"` matching the active span context alongside any fluent key-value members, and omits them once MDC is cleared

#### Scenario: Server ECS JSON records serialize exception metadata as structured JSON fields
- **GIVEN** `:server` logs an `ERROR` event accompanied by a Java `Throwable`
- **WHEN** the structured console encoder formats the event
- **THEN** the entire log record remains a single valid JSON line containing structured `error.type`, `error.message`, and `error.stack_trace` fields rather than unescaped multi-line plain-text stack traces

### Requirement: In-process OpenTelemetry tracing and async MDC context propagation with quiet-by-default OTLP export
The `:server` **Module Composition Root** SHALL enable `spring-boot-starter-opentelemetry` in `server/src/main/resources/application.yaml` using standard `management.*` keys (`open-telemetry` conventions, `trace-id-ratio` `1.0` sampling, W3C-only inbound consumption, baggage disabled, and auto-configured async MDC propagation, with zero custom `TAYT_OTEL_*` wrapper placeholders), while disabling OTLP trace, metric, and log exporters by default and keeping external OIDC calls non-propagating.

#### Scenario: Inbound HTTP request without traceparent generates fresh OpenTelemetry traceId and spanId in MDC
- **GIVEN** `:server` is running and receives an HTTP request without a `traceparent` header
- **WHEN** Spring MVC handles the request
- **THEN** OpenTelemetry starts a root span, populates SLF4J MDC with a 32-character lowercase hexadecimal `traceId` and 16-character lowercase hexadecimal `spanId` for the duration of request handling, and clears MDC when request processing completes

#### Scenario: Inbound W3C traceparent header continues existing traceId with a child spanId
- **GIVEN** `:server` receives an HTTP request carrying a valid W3C `traceparent` header `00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01`
- **WHEN** Spring MVC handles the request and logs an event
- **THEN** SLF4J MDC and the emitted ECS JSON log record preserve `"traceId": "4bf92f3577b34da6a3ce929d0e0e4736"` while assigning a distinct 16-character lowercase hexadecimal child `"spanId"` (ignoring non-W3C B3 headers and replacing all-zero W3C trace IDs)

#### Scenario: Async task execution propagates OpenTelemetry trace context and SLF4J MDC across threads
- **GIVEN** an active OpenTelemetry observation and SLF4J MDC `traceId` are present on a request virtual thread in `:server`
- **WHEN** work is dispatched onto Spring's auto-configured `AsyncTaskExecutor`
- **THEN** the auto-configured `ContextPropagatingTaskDecorator` restores the parent `traceId` into SLF4J MDC on the worker thread for the duration of the task and clears it afterward

#### Scenario: Standalone server startup and request handling emit zero OTLP collector connection errors by default
- **GIVEN** `:server` starts and serves traffic with no OTLP collector listening on `localhost:4317` or `localhost:4318` and no `management.*` OTLP export or `OTEL_EXPORTER_OTLP_*` overrides supplied
- **WHEN** requests, external OIDC calls, and background cleanup tasks execute
- **THEN** in-process span creation and MDC **Correlation ID** population remain active, caller `traceparent`/`tracestate` headers are not leaked to external OIDC endpoints, and zero OTLP network export attempts or `ConnectException` errors are logged

### Requirement: Unified `X-Trace-Id` HTTP response header correlation
The `:api` module SHALL register an `@NullMarked` Servlet filter (`ApiTraceIdFilter`) in `ApiModuleConfiguration` (**Module Configuration**) that reads the active 32-character lowercase hexadecimal `traceId` from SLF4J MDC (keeping `:api` independent of OpenTelemetry and Micrometer Tracing libraries) and writes it to the `X-Trace-Id` HTTP response header on normal, error, and `finally`-completed dispatches.

#### Scenario: Server echoes active 32-hex OpenTelemetry traceId in X-Trace-Id response header
- **GIVEN** `:server` handles any public request (`GET /healthz` or `/api/auth/*`) with OpenTelemetry tracing active
- **WHEN** `:server` writes the HTTP response (whether generated from a new root trace or continued from an inbound W3C `traceparent` header)
- **THEN** the response includes `X-Trace-Id` equal to the 32-character lowercase hexadecimal **Correlation ID** recorded in `:server`'s structured JSON logs for that request

#### Scenario: Sanitized 500 and 503 ProblemDetail responses include X-Trace-Id matching server error log
- **GIVEN** a request to `/api/auth/*` triggers a sanitized HTTP `500` or `503` RFC 9457 `application/problem+json` response handled by `ApiExceptionHandler`
- **WHEN** `:server` logs the failure and returns the `ProblemDetail` response
- **THEN** the HTTP response body leaks zero internal stack traces while its `X-Trace-Id` response header matches the `"traceId"` field on the corresponding `ERROR` log record

#### Scenario: Missing or invalid MDC traceId omits X-Trace-Id rather than emitting malformed values
- **GIVEN** `ApiTraceIdFilter` executes in a standalone non-traced `:api` slice test where SLF4J MDC `traceId` is absent, all-zero, or does not match `\A[0-9a-f]{32}\z`
- **WHEN** the HTTP response is written
- **THEN** `ApiTraceIdFilter` omits the `X-Trace-Id` header so no malformed **Correlation ID** is ever emitted on the wire

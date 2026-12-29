## MODIFIED Requirements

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

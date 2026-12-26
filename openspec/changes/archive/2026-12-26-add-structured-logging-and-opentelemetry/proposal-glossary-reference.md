# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name of the platform gaining structured ECS JSON server logging, plain-text test logging, and OpenTelemetry request correlation. |
| Skein | `glossary/business.md` | Public product name of the platform operated during Alpha deployments. |
| App | `glossary/business.md` | Browser-facing SolidJS web application in `:frontend` whose generated OpenAPI TypeScript schema stays synchronized with `X-Trace-Id` response headers. |
| User | `glossary/business.md` | Authenticated account holder whose `/api/auth/*` sign-in, session, and logout flows emit correlated `X-Trace-Id` headers and ECS JSON logs. |
| Profile | `glossary/business.md` | Portable personal details returned by `/api/auth/session` alongside the new `X-Trace-Id` response header contract. |
| Correlation ID | `glossary/technical.md` | Unified W3C OpenTelemetry 128-bit `traceId` linking inbound `traceparent` headers, outbound `X-Trace-Id` headers, and SLF4J MDC fields in ECS JSON logs. |
| Liveness Probe | `glossary/technical.md` | Actuator `/actuator/health/liveness` endpoint on `:8081` verified alongside structured logging in Docker Compose acceptance scenarios. |
| Readiness Probe | `glossary/technical.md` | Actuator `/actuator/health/readiness` endpoint on `:8081` verified alongside structured logging in Docker Compose acceptance scenarios. |
| Internal Management Port | `glossary/technical.md` | Dedicated `:8081` management listener isolating Actuator probes from public port `:8080`. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress (`haproxy`) forwarding `traceparent` and `X-Trace-Id` headers while preserving synthetic offline `500` JSON fallbacks. |
| Static Web Tier | `glossary/technical.md` | Read-only Caddy container (`frontend`) verified alongside `server` in Compose integration suites. |
| Module Composition Root | `glossary/technical.md` | `ServerApplication` in `:server` configuring ECS JSON logging, OpenTelemetry tracing, and async MDC context propagation. |
| Version Catalog | `glossary/technical.md` | Centralized `gradle/libs.versions.toml` manifest declaring BOM-managed `spring-boot-starter-opentelemetry` and `spring-boot-micrometer-tracing-test`. |
| Java Platform | `glossary/technical.md` | `:parent` and `:bom` platform modules governing Spring Boot BOM alignment and internal module constraints. |
| Module Configuration | `glossary/technical.md` | Explicit `@Configuration(proxyBeanMethods = false)` `ApiModuleConfiguration` registering `ApiTraceIdFilter` without component scanning. |
| Package-to-Module Parity | `glossary/technical.md` | Structural invariant keeping each module confined to `org.larpconnect.tayt.<module>` and isolating OpenTelemetry packages to `:server`. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` non-null default enforced across new logging, tracing, and HTTP filter classes. |
| IOSP-Lite | `glossary/technical.md` | Behavioral isolation rule separating orchestration from internal logic and I/O in new filter and configuration components. |
| Pure Factory Isolation | `glossary/technical.md` | Behavioral rule isolating `new` object instantiation into dedicated factory methods. |
| Ephemeral Credential | `glossary/technical.md` | Per-run `SecureRandom` database credentials used by Testcontainers when booting `compose.yaml` in `:integration`. |

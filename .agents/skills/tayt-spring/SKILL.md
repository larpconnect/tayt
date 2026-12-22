---
name: tayt-spring
description: Architecture, implementation, and code-review guide for Thin Spring patterns and modern best practices on Spring Boot 4.2+, Spring Framework 7.1+, and Java 25+. Use whenever designing, scaffolding, coding, upgrading, or reviewing Spring Boot 4.x applications, bean wiring, modular monolith boundaries, JSpecify null safety, virtual threads, transaction/RLS boundaries, RestClient or HTTP interface clients, ProblemDetail error handling, AMQP, testing, or JDK 25 AOT Cache Docker builds.
---

# Tayt Spring Boot 4

Apply "Thin Spring" design and current Spring Boot 4.2+ / Spring Framework 7.1+ best practices on Java 25+ so applications gain Spring's turnkey edge integrations without runtime magic, bloated classpaths, or framework lock-in inside domain logic.

## When to Use

- Designing or scaffolding a new Spring Boot 4.2+ / Spring Framework 7.1+ service or modular monolith.
- Reviewing Spring configuration, dependency injection, JPA/Hibernate transactions, or security adapters for hidden framework overhead.
- Migrating or upgrading code to Spring Boot 4.2+ and Spring Framework 7.1+ idioms.
- Configuring Java 25 virtual threads, JSpecify null safety, RestClient HTTP services, or JDK 25 Project Leyden AOT Cache containers.

## Core Steps

### 1. Enforce Modular Starters and Domain Isolation

Keep core business logic as plain, annotation-free Java classes so domain code compiles fast, tests run in milliseconds, and Spring stays confined to outer adapters.

- Declare only focused Spring Boot 4 modular starters (such as `spring-boot-starter-webmvc`, `spring-boot-starter-flyway`, `spring-boot-starter-jackson`) and matching `-test` starters rather than umbrella dependencies.
- Keep `domain` and `application` packages free of `org.springframework.web.*`, `org.springframework.security.*`, and `@Component` annotations. Use plain constructor injection everywhere.
- Verify boundaries automatically in CI with ArchUnit tests.

```java
@ArchTest
static final ArchRule domainIsSpringFree = noClasses()
    .that().resideInAPackage("..domain..")
    .should().dependOnClassesThat()
    .resideInAnyPackage("org.springframework..");
```

### 2. Wire Beans Explicitly (No ComponentScan Sprawl)

Prefer explicit, AOT-friendly wiring over reflection-heavy classpath scanning and CGLIB configuration proxies.

- Default to Spring Framework 7's `BeanRegistrar` for programmatic, conditional, AOT-compatible registration. In Framework 7.1+, use `BeanRegistry#containsBean` when building reusable conditional registrars.
- For declarative adapter wiring, always set `@Configuration(proxyBeanMethods = false)` to disable CGLIB subclass proxying on configuration classes.

```java
public final class NotificationRegistrar implements BeanRegistrar {
    @Override
    public void register(BeanRegistry registry, Environment env) {
        if (!registry.containsBean(Notifier.class)) {
            boolean smtpEnabled = env.getProperty("app.mail.enabled", Boolean.class, false);
            registry.registerBean(
                Notifier.class,
                spec -> spec.supplier(ctx -> smtpEnabled
                    ? new SmtpNotifier(ctx.bean(MailSender.class))
                    : new NoopNotifier()));
        }
    }
}
```

### 3. Enforce Compile-Time Null Safety with JSpecify

Spring Framework 7+ annotates its API surface with JSpecify. Match this across every application module so nullability bugs fail at compile time.

- Annotate every `package-info.java` (or `module-info.java`, which Framework 7.1+ discovers alongside `package-info`) with `@NullMarked` from `org.jspecify.annotations`.
- Mark genuinely nullable parameters, fields, and return types explicitly with `@Nullable`.
- Wire a compile-time null checker (such as NullAway or Error Prone) in Gradle so violations fail the build.

### 4. Make Data Access, Transactions, and Virtual-Thread Backpressure Explicit

Java 25 virtual threads remove the accidental concurrency cap of fixed servlet thread pools. Pair virtual threads with strict database connection discipline.

- Enable virtual threads (`spring.threads.virtual.enabled=true`) for imperative Servlet + JDBC workloads.
- Disable Open-Session-In-View (`spring.jpa.open-in-view=false`) so database connections are never held during view or JSON serialization.
- Enable lazy connection fetching (`spring.datasource.connection-fetch=lazy`, Spring Boot 4.1+) to wrap the pool in `LazyConnectionDataSourceProxy` so read-cached or validation-rejected transactions never acquire a physical database connection.
- Replace `@Transactional` annotations on sensitive or multi-tenant operations with an explicit `TransactionTemplate` wrapper (for example, a `TenantTransactionRunner`). This eliminates AOP self-invocation bugs and guarantees session-scoped SQL setup (such as PostgreSQL `SET LOCAL` for Row-Level Security) runs inside the exact transaction boundary.
- Never hold a database transaction open across remote HTTP, object-storage, or broker calls. Use a transactional outbox table when emitting events on state changes.
- Bound virtual-thread fan-in against database pools and downstream APIs using HikariCP pool limits and Spring Framework 7's built-in `@ConcurrencyLimit`.
- Use Spring Framework 7's built-in `@Retryable` (and Framework 7.1's `RetryListener` overloads receiving `RetryState`) for transient external I/O retries rather than adding external retry frameworks.

### 5. Use Modern HTTP Clients, Contracts, and Error Handling (7.1+)

- Use `RestClient` and declarative `@HttpExchange` interfaces registered via `@ImportHttpServices`. Never introduce `RestTemplate` (formally deprecated in Framework 7.1, scheduled for removal in 8.0).
- When calling user-supplied or externally configured URLs (such as webhooks), configure Spring Boot 4.1+'s `InetAddressFilter` on the HTTP client to mitigate SSRF.
- Set HTTP client timeouts explicitly: in Framework 7.1+, `0` consistently means no timeout, while negative or sub-millisecond durations are rejected.
- Bind incoming request payloads to immutable Java `record` DTOs via constructor binding or explicit `allowedFields`. Never use deprecated `DataBinder.disallowedFields`.
- For RFC 9457 `ProblemDetail` responses, set `instance` explicitly or via an `ErrorResponse.Interceptor` (Framework 7.1+ no longer auto-populates `instance` with the request path). Register an `ErrorResponseViewResolver` when browsers should receive HTML error templates while API clients receive ProblemDetail JSON.
- Consider RFC 10008 `RequestMethod.QUERY` (supported in Framework 7.1+) for idempotent search/filter endpoints that need a request body.

### 6. Use Current Messaging, Observability, and Startup Tooling (Boot 4.2+)

- For new RabbitMQ or AMQP 1.0 integrations, prefer Spring Boot 4.2's AMQP 1.0 starters (`spring-boot-starter-amqp-rabbitmq` or generic `spring-boot-starter-amqp`) configured with SSL bundles and explicit credentials.
- Enable OpenTelemetry semantic conventions opt-in (`management.opentelemetry.enabled` and OTLP SSL bundles) and rely on Boot 4.1+'s automatic Micrometer context propagation across `@Async`.
- Add `spring-boot-properties-migrator` during upgrades and enable its fail-on-error/warning mode (Boot 4.2+) in CI to catch deprecated configuration properties before deployment.
- Ship production containers with JDK 25 Project Leyden AOT Cache plus extracted JAR layers instead of default fat-JAR execution:

```dockerfile
# Training stage (must match runtime JDK, OS, CPU arch, and exact classpath)
RUN java -Djarmode=tools -jar app.jar extract --destination application
WORKDIR /workspace/application
RUN java -XX:AOTCacheOutput=app.aot -Dspring.context.exit=onRefresh -jar app.jar

# Runtime entrypoint
ENTRYPOINT ["java", "-XX:AOTCache=app.aot", "-jar", "app.jar"]
```

### 7. Keep Tests Fast and Mostly Spring-Free

- Keep roughly 80% of the test suite as pure JUnit 6 unit tests instantiating plain domain objects directly with no Spring context.
- Use modular `-test` starters (`spring-boot-starter-webmvc-test`, etc.) for narrow HTTP and security slice tests.
- Use `RestTestClient` (supports multipart requests with MockMvc in Framework 7.1+) paired with JsonUnit (`net.javacrumbs.json-unit:json-unit-core`) instead of unmaintained JSONassert.
- Run Testcontainers against the real database engine to test migrations, RLS isolation, and `TransactionTemplate` boundaries.
- Integration tests may lean more heavily on spring.

## Verification Checklist

Run these checks before approving a Thin Spring implementation or upgrade:

- `./gradlew test` passes with ArchUnit confirming zero Spring imports in domain packages and `spring.jpa.open-in-view=false` verified in application config.
- Grep confirms zero usages of `RestTemplate`, `DataBinder.disallowedFields`, `HandlerMappingIntrospector`, or `@Configuration` without `proxyBeanMethods = false` (except where inter-bean proxying is explicitly justified).
- Every domain and adapter package declares `@NullMarked` in `package-info.java` or `module-info.java`.
- Container smoke test boots with `-XX:AOTCache=app.aot` and returns healthy from `/actuator/health/readiness`.

## Gotchas

- **Removed `HandlerMappingIntrospector` (Framework 7.1):** Do not inject it as a `CorsConfigurationSource`. Use `DispatcherServlet` CORS and `PreFlightRequestHandler` (`DefaultPreFlightRequestHandler`) instead.
- **No automatic JAXB on servers (Framework 7.1):** Server `HttpMessageConverters` no longer auto-detect JAXB to avoid wasted CPU. Register `Jaxb2RootElementHttpMessageConverter` via `WebMvcConfigurer` only if XML support is required.
- **Static resource root restriction (Framework 7.1):** Configuring `classpath:` or `classpath:/` as a static location now fails at startup. Always scope to a subdirectory such as `classpath:/static/`.
- **Strict MIME parsing (Framework 7.1):** Duplicate media-type parameters or valueless parameters (such as `text/plain;foo`) now trigger `406` or `InvalidMediaTypeException`.
- **Forwarded header constructors (Framework 7.1):** Default constructors of `ForwardedHeaderFilter` and `ForwardedHeaderTransformer` are deprecated; pass the explicit boolean selecting RFC `Forwarded` vs `X-Forwarded-*`.
- **Multipart converter change (Framework 7.1):** `AllEncompassingFormHttpMessageConverter` is deprecated and removed from defaults in favor of `MultipartHttpMessageConverter`.
- **Hibernate multi-tenancy (Framework 7.1):** `SpringBeanContainer` now resolves `MultiTenantConnectionProvider` as a managed Spring bean cleanly, aligning with Hibernate 7.3+ / 8.0 SPI.
- **AOT Cache invariance (JDK 25):** The `app.aot` cache requires identical JDK build, OS, CPU architecture, and classpath JARs between training and runtime. Always generate it inside the final container build stage.

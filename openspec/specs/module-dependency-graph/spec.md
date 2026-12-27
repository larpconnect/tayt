# module-dependency-graph Specification

## Purpose
Defines the centralized **Version Catalog**, the `:parent` and `:bom` **Java Platform** modules, the acyclic multi-module dependency graph, and **Package-to-Module Parity** with `@NullMarked` package defaults across **Tayt** modules.

## Requirements

### Requirement: Centralized Version Catalog constrained to active slice dependencies
All third-party JVM library, Gradle plugin, and Spotless tool versions MUST be declared exclusively in `gradle/libs.versions.toml` and limited to active modules (`:parent`, `:bom`, `:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:frontend`, `:integration`), while `:frontend` npm versions MUST be locked in `frontend/package.json` and `frontend/package-lock.json`.

#### Scenario: Build scripts resolve versions from the centralized catalog
- **GIVEN** `gradle/libs.versions.toml` declares the build, Node Gradle plugin (`gradle-node-plugin`), Biome formatter version, Spring Boot and Spring Security coordinates (including WebMVC, Actuator/Health, JDBC, OpenTelemetry `spring-boot-starter-opentelemetry`, Micrometer Tracing Test `spring-boot-micrometer-tracing-test`, Spring Security `spring-boot-starter-security`, `spring-boot-starter-security-oauth2-client`, `spring-boot-starter-security-test`, `spring-security-core`, `spring-security-web`, `spring-security-test`, `spring-security-oauth2-jose`, and BOM-managed `caffeine`), HikariCP, Flyway (`flyway-core` and `flyway-database-postgresql`), Logback (`logback-classic`), PostgreSQL JDBC driver, OpenAPI schema validation, Cucumber, Testcontainers (including `testcontainers-selenium`), Selenium WebDriver, and ArchUnit coordinates
- **WHEN** `build-logic` and subproject build scripts are evaluated
- **THEN** all Gradle plugin versions, Spotless tool versions, and external JVM dependency coordinates resolve from the **Version Catalog** (with Spring Boot, Spring Security, and Testcontainers BOM-managed library versions governed via `:parent`) without hardcoded duplicate version strings

#### Scenario: Unrequested runtime libraries are omitted
- **GIVEN** the active serving, frontend, Spring Security OIDC authentication, observability, database, and Flyway migration slice excludes JVM ORM layers, `spring-session-jdbc`, unstable `-alpha` OpenTelemetry Logback appenders, message brokers, and object storage
- **WHEN** `gradle/libs.versions.toml`, `frontend/package.json`, and module build scripts are inspected
- **THEN** no unrequested dependencies (such as Hibernate/JPA, Liquibase, `spring-session-jdbc`, `opentelemetry-logback-appender-*`, RabbitMQ/AMQP clients, or S3 SDKs) are declared

### Requirement: Platform version alignment via `:parent` and `:bom`
The `:parent` **Java Platform** SHALL declare only external dependency constraints and imported BOMs, and the `:bom` **Java Platform** SHALL import `:parent` and declare constraints for all internal Java modules (`:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, and `:integration`).

#### Scenario: Inspecting `:parent` platform constraints
- **GIVEN** `:parent` applies `tayt-platform`
- **WHEN** its declared dependencies are evaluated
- **THEN** `:parent` contains only external BOM imports (including JUnit, Spring Boot, Cucumber, and Testcontainers BOMs) and external dependency constraints and produces no compiled bytecode

#### Scenario: Inspecting `:bom` platform constraints
- **GIVEN** `:bom` applies `tayt-platform`
- **WHEN** its declared dependencies are evaluated
- **THEN** `:bom` declares `:parent` and constrains the internal modules `:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, and `:integration`

### Requirement: Ten-module serving, frontend, database, and migration dependency topology
The root `settings.gradle.kts` MUST include only the ten modules `:parent`, `:bom`, `:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:frontend`, and `:integration` (plus `build-logic` as an included build), wired in a strictly acyclic dependency graph matching their declared scopes.

#### Scenario: Verifying `:test` and `:common` dependency scopes
- **GIVEN** `:test` and `:common` apply `tayt-library`
- **WHEN** their dependency configurations are inspected
- **THEN** `:test` exposes JUnit 6, AssertJ, Mockito, and BOM-managed Logback (`logback-classic`) as `api` dependencies alongside `test/src/main/resources/logback-test.xml` without Testcontainers, depends on `:parent`, and runs its own tests using `:test`; and `:common` exposes SLF4J and Guava as `api` dependencies, depends on `:parent`, remains free of `org.springframework..`, `io.opentelemetry..`, and `io.micrometer.tracing..`, and uses `:test` for unit tests

#### Scenario: Verifying `:api` library dependency scopes
- **GIVEN** `:api` applies `tayt-library`
- **WHEN** its dependency configurations are inspected
- **THEN** `:api` depends on `:parent`, `:common`, and focused Spring MVC, Health, and Spring Security (`spring-security-core`) coordinates, exposes its HTTP contract (`/healthz`, `/api/auth/*`, and `/api/v1/*`, including `X-Trace-Id` response correlation), `TaytAuthenticatedPrincipal`, `record` DTOs, service ports, and **Module Configuration** without depending on `:database`, `:migration`, `:server`, `io.opentelemetry..`, or `io.micrometer.tracing..`, and uses `:test`, Spring MVC test utilities, and Spring Security test utilities (`spring-security-web` / `spring-security-test` / `spring-boot-starter-security-test`) for unit and slice verification

#### Scenario: Verifying `:database` library dependency scopes
- **GIVEN** `:database` applies `tayt-library`
- **WHEN** its dependency configurations are inspected
- **THEN** `:database` depends on `:parent` and `:common` alongside focused Spring JDBC/Transaction/Health, HikariCP, and PostgreSQL JDBC driver coordinates without depending on `:api`, `:migration`, `:server`, Flyway, `org.springframework.security..`, `io.opentelemetry..`, or `io.micrometer.tracing..`, and uses `:test` and focused Spring test utilities without Testcontainers

#### Scenario: Verifying `:migration` application dependency scopes
- **GIVEN** `:migration` applies `tayt-application`
- **WHEN** its dependency configurations are inspected
- **THEN** `:migration` depends on `:parent` and `:common` alongside Flyway (`flyway-core`, `flyway-database-postgresql`), PostgreSQL JDBC driver, and Logback coordinates with zero dependency on `org.springframework..`, `io.opentelemetry..`, `io.micrometer.tracing..`, `:api`, `:database`, or `:server`, and uses `:test` for unit tests without Testcontainers

#### Scenario: Verifying `:frontend` non-JVM dependency scopes
- **GIVEN** `:frontend` applies `tayt-frontend`
- **WHEN** its project configuration and inputs are inspected
- **THEN** `:frontend` consumes `api/src/main/resources/openapi/openapi.json` strictly as a declared contract file input for TypeScript schema generation without applying `JavaPlugin`, without entering `:bom` **Java Platform** JVM constraints, and without creating any circular dependency with `:api`, `:server`, or `:integration`

#### Scenario: Verifying `:server` dependency scopes and omitted modules
- **GIVEN** `:server` applies `tayt-application` and `:integration` applies `tayt-library`
- **WHEN** the Gradle project graph is resolved
- **THEN** `:server` depends on `:common`, `:api`, `:database`, BOM-managed `spring-boot-starter-opentelemetry`, BOM-managed `spring-boot-starter-security`, BOM-managed `spring-boot-starter-security-oauth2-client`, BOM-managed `spring-security-oauth2-jose`, and BOM-managed `caffeine` alongside WebMVC, Actuator, and JDBC starters (plus `spring-boot-starter-security-test` and `spring-boot-micrometer-tracing-test` in test scope, without depending on `:migration`, `:frontend`, or Flyway), `:integration` depends on internal Java modules only in test scope alongside Cucumber, Testcontainers (`testcontainers`, `testcontainers-junit-jupiter`, `testcontainers-selenium`), Selenium WebDriver, and ArchUnit while tracking `frontend/` and `docker/` as Compose test inputs, no circular project dependencies exist, and deferred modules (`:messaging`, `:media`, `:cache`) are not registered

### Requirement: Package-to-Module Parity and nullability defaults across modules
Each Java module (`:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:integration`) SHALL declare a single top-level package under `org.larpconnect.tayt.<module>` annotated with JSpecify `@NullMarked` in `package-info.java`, packaging `:migration` and `:server` as executable applications while keeping `:integration` free of production classes.

#### Scenario: Verifying package parity and nullability defaults
- **GIVEN** the source trees for `:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, and `:integration`
- **WHEN** the Java packages are inspected
- **THEN** each module owns only `org.larpconnect.tayt.<module>` and defines `@NullMarked` in its main `package-info.java`

#### Scenario: Executing bootstrap smoke stubs and tests
- **GIVEN** `:test` and `:common` retain their tested foundation classes, `:migration` implements the Flyway CLI runner and versioned SQL migrations, `:api`, `:database`, and `:server` implement the HTTP healthcheck and `/api/auth/*` Google OIDC authentication slice, and `:integration` houses only test suites
- **WHEN** `./gradlew test`, `:migration:installDist`, and `:server:installDist` execute
- **THEN** all unit tests pass, `:migration` packages cleanly with its declared `org.larpconnect.tayt.migration.MigrationApplication` main class, `:server` packages cleanly with its declared `org.larpconnect.tayt.server.ServerApplication` main class, and `:integration/src/main/java` contains no functional classes beyond `package-info.java`

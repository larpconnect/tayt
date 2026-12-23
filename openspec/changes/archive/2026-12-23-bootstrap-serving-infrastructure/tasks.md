## 1. [SEQ] Build Foundation, Version Catalog, and Module Registration

- [x] 1.1 [SEQ] Add verified versions and coordinates for Spring Boot `4.2.1`, NetworkNT `json-schema-validator` `3.0.9`, Cucumber `8.1.0`, Testcontainers `2.0.5`, and ArchUnit `1.5.1` to `gradle/libs.versions.toml` and import their BOMs/constraints in `parent/build.gradle.kts` per `adr/0002-centralize-versions-in-catalog-and-platforms.md` and `specs/module-dependency-graph/spec.md`.
- [x] 1.2 [SEQ] Register `:api` and `:integration` in `settings.gradle.kts` and `bom/build.gradle.kts`, create `api/build.gradle.kts` and `integration/build.gradle.kts` (`tayt-library`), update `server/build.gradle.kts` (`:api`, `spring-boot-starter-webmvc`, `spring-boot-starter-actuator`), add `@NullMarked` `package-info.java` files in `api/src/main/java/org/larpconnect/tayt/api/` and `integration/src/main/java/org/larpconnect/tayt/integration/`, and verify `./gradlew spotlessCheck dependencies` succeeds.

## 2. Slice A (Parallel after Group 1) — `:api` OpenAPI Contract, Health Endpoint, and Drift Guards

- [x] 2.1 Create `api/src/main/resources/openapi/openapi.json` (OpenAPI `3.1.0`) defining `GET /healthz` with closed (`additionalProperties: false`) `200` and `500` `application/json` schemas requiring `status` (`"UP"` or `"DOWN"`) per `adr/0004-spec-first-openapi-with-dual-drift-guards.md` and `specs/healthcheck-api/spec.md`.
- [x] 2.2 Implement `org.larpconnect.tayt.api.health` (`@NullMarked` `package-info.java`, `HealthStatus`, `HealthResponse` record, `HealthStatusEvaluator`, **IOSP-Lite** `DefaultHealthStatusEvaluator` evaluating Spring `HealthContributorRegistry` and `ApplicationAvailability`, and `HealthzController`) and wire them explicitly in `org.larpconnect.tayt.api.ApiModuleConfiguration` (`@Configuration(proxyBeanMethods = false)`) per `adr/0003-explicit-spring-module-configuration.md`.
- [x] 2.3 Implement `:api` unit tests, `OpenApiRouteParityTest` (comparing `RequestMappingHandlerMapping` routes against `openapi.json`), and JSON Schema 2020-12 wire-validated HTTP slice tests covering `200` `{"status": "UP"}`, `500` `{"status": "DOWN"}` (degraded contributor and `REFUSING_TRAFFIC`), and closed-schema rejection of extra fields, passing `./gradlew :api:check`.

## 3. Slice B (Parallel after Group 1) — Docker, HAProxy Front Door Proxy, and Compose Topology

- [x] 3.1 Create `.dockerignore` and multi-stage `docker/server/Dockerfile` (`eclipse-temurin:25.0.5.1_2-jdk-noble` build stage caching wrapper, catalog, `build-logic`, and runtime module layers while excluding `integration/`; unprivileged `eclipse-temurin:25.0.5.1_2-jre-noble` runtime stage launching `:server` with `--enable-preview`).
- [x] 3.2 Create `docker/haproxy/Dockerfile` (`haproxy:3.4.10-alpine3.25`), `docker/haproxy/haproxy.cfg` (forwarding public routes to `server:8080`, denying `/actuator` and `/actuator/*`, probing `GET /actuator/health/liveness` on `server:8081`, and emitting HTTP `500` `application/json` `{"status":"DOWN"}` when `server` is down or returns `502`/`503`/`504`), and root `compose.yaml` wiring only `haproxy` and `server` per `specs/serving-infrastructure/spec.md`.

## 4. Slice C (Parallel after Group 1) — Developer Documentation

- [x] 4.1 Update `README.md` to document the seven-module layout (`:parent`, `:bom`, `:test`, `:common`, `:api`, `:server`, `:integration`), Docker and Docker Compose prerequisites, Gradle verification commands, and `docker compose up --build` / `/healthz` usage per `specs/build-ci-and-docs/spec.md`.

## 5. [SEQ] `:server` Spring Boot Composition Root and Internal Management Port

- [x] 5.1 [SEQ] Upgrade `server/src/main/java/org/larpconnect/tayt/server/ServerApplication.java` to the Spring Boot `4.2.1` **Module Composition Root** explicitly importing `ApiModuleConfiguration`, add `server/src/main/resources/application.properties` (`spring.threads.virtual.enabled=true`, `server.port=8080`, `management.server.port=8081`, liveness/readiness probes enabled only on `:8081`), and implement `DrainFileHealthIndicator` under `org.larpconnect.tayt.server.health` (`@NullMarked` `package-info.java`) per `adr/0003-explicit-spring-module-configuration.md`.
- [x] 5.2 [SEQ] Implement `:server` unit and Spring port-isolation tests (`ServerApplicationTest` and `DrainFileHealthIndicatorTest`) verifying `/healthz` on `:8080`, Actuator probes isolated to `:8081` and absent from `:8080`, and drain-file health transitions, passing `./gradlew :server:check :server:installDist`.

## 6. [SEQ] `:integration` ArchUnit and Cucumber Compose Suite & Final Verification

- [x] 6.1 [SEQ] Implement ArchUnit restriction tests in `integration/src/test/java/org/larpconnect/tayt/integration/arch/` enforcing **Package-to-Module Parity**, downward/outward-only acyclic package dependencies, at most one `@Configuration(proxyBeanMethods = false)` **Module Configuration** per library module with no sibling `@Import`, `:integration` test-type exclusivity (Cucumber + ArchUnit only), and zero `org.testcontainers..` usages outside `:integration`.
- [x] 6.2 [SEQ] Implement Cucumber acceptance scenarios (`integration/src/test/resources/features/healthcheck.feature`), Testcontainers `ComposeContainer` step definitions against `compose.yaml`, and OpenAPI `3.1` wire validation in `integration/src/test/java/org/larpconnect/tayt/integration/cucumber/` verifying `200` `{"status": "UP"}`, live-unhealthy `:server` `500` `{"status": "DOWN"}`, unreachable-backend `haproxy` `500` `{"status": "DOWN"}`, recovery to `200` `{"status": "UP"}`, and `/actuator/*` edge denial.
- [x] 6.3 [SEQ] Execute `./gradlew check build` end-to-end across all seven modules and run `openspec validate bootstrap-serving-infrastructure --type change --strict`.

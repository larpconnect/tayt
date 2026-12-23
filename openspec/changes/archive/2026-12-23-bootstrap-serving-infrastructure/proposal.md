## Why

**Tayt** currently has a verified Gradle 9.9.4 and Java 25 build foundation, but `:server` is still a non-functional bootstrap stub with no HTTP runtime, API contract, reverse-proxy ingress, container packaging, or end-to-end acceptance harness. Establishing a runnable **Walking Skeleton** serving slice—putting a Spring Boot 4.x `:server` behind an HAProxy **Front Door Proxy** in Docker Compose with a real, OpenAPI-governed `GET /healthz` endpoint and automated Cucumber verification—proves the serving and contract pipeline before domain features and stateful stores are introduced.

## What Changes

- Expand the multi-module Gradle topology from five to seven modules by adding `:api` (`org.larpconnect.tayt.api`) and `:integration` (`org.larpconnect.tayt.integration`), while updating `gradle/libs.versions.toml`, the `:parent` **Java Platform**, and the `:bom` **Java Platform** with verified versions for Spring Boot `4.2.1`, OpenAPI JSON Schema validation, Cucumber `8.1.0`, Testcontainers `2.0.5`, and ArchUnit `1.5.1`.
- Author a canonical spec-first OpenAPI 3.1 contract (`openapi.json` with strict `additionalProperties: false` schemas) in `:api` defining `GET /healthz` with uniform `application/json` responses: HTTP `200` `{"status": "UP"}` when healthy and HTTP `500` `{"status": "DOWN"}` otherwise.
- Implement `:api` using **Null-Marked** Java 25 `record` DTOs, **IOSP-Lite** and **Pure Factory Isolation** separation, and a single explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** class (`ApiModuleConfiguration`) without broad component scanning.
- Enforce OpenAPI contract fidelity through two automated drift guards:
  1. A Spring route-parity test verifying a 1-to-1 match between `openapi.json` operations and registered Spring MVC routes.
  2. Automatic wire-level OpenAPI response validation across HTTP slice tests and Cucumber end-to-end requests.
- Upgrade `:server` from a non-functional bootstrap stub to the Spring Boot `4.2.1` **Module Composition Root** on Java 25 virtual threads, explicitly importing `:api`'s **Module Configuration**, serving public `GET /healthz` on `:8080` backed by real Spring health and application-availability contributors, and isolating Spring Actuator **Liveness Probe** (`/actuator/health/liveness`) and **Readiness Probe** (`/actuator/health/readiness`) endpoints on `:8081` (**Internal Management Port**).
- Add self-contained container and local orchestration assets (`compose.yaml`, multi-stage `docker/server/Dockerfile`, and `docker/haproxy/`) launching only `haproxy` (**Front Door Proxy**) and `server`, where `haproxy` forwards public traffic to `:server:8080`, blocks external `/actuator/*` paths, probes `:server` liveness on `:8081`, and maps `502`/`503`/`504` proxy errors to an OpenAPI-conformant `500` `{"status": "DOWN"}` JSON fallback when `:server` is booting or unreachable.
- Implement `:integration` containing exclusively:
  1. ArchUnit boundary tests enforcing **Package-to-Module Parity**, **Module Configuration** isolation, acyclic dependencies, and restriction of `org.testcontainers..` strictly to `:integration`.
  2. Cucumber acceptance tests booting the real `compose.yaml` stack via Testcontainers `ComposeContainer` during `./gradlew check` and verifying `200` healthy responses, `500` unhealthy `:server` responses, `500` unreachable-backend `haproxy` fallback responses, OpenAPI wire conformance, and `/actuator/*` ingress denial.
- Update `README.md` to document the seven-module layout, Docker prerequisite for `:integration` and local serving, and `docker compose` / `/healthz` verification commands.
- Explicitly exclude databases (PostgreSQL), message brokers (RabbitMQ), caching tiers, and the **Static Web Tier** from this slice.

## Capabilities

### New Capabilities
- `healthcheck-api`: Canonical OpenAPI 3.1 contract (`openapi.json`) for `GET /healthz`, `:api` **Module Configuration** and `:server` **Module Composition Root** wiring, real Spring health/availability evaluation (`200` `{"status": "UP"}` vs. `500` `{"status": "DOWN"}`), **Internal Management Port** isolation for **Liveness Probe** and **Readiness Probe** endpoints, and automated route-parity and wire-schema drift guards.
- `serving-infrastructure`: Self-contained Docker Compose topology (`compose.yaml`, `docker/server/Dockerfile`, `docker/haproxy/`) fronting `:server` with the HAProxy **Front Door Proxy** (including `/actuator/*` denial and `500` `{"status": "DOWN"}` JSON fallback on backend unavailability), verified automatically in `./gradlew check` by `:integration` Cucumber/Testcontainers scenarios and ArchUnit structural tests.

### Modified Capabilities
- `module-dependency-graph`: Expands the centralized **Version Catalog**, `:parent` and `:bom` **Java Platform** constraints, and Gradle DAG from the initial five foundation-only modules to the seven-module serving topology adding `:api` and `:integration`, and replaces the non-functional `:server` smoke-stub constraint with the executable Spring Boot **Module Composition Root**.
- `build-ci-and-docs`: Updates `README.md` requirements from the five-module bootstrap layout to the seven-module layout and Docker Compose serving workflow, and includes `:integration` container-backed Cucumber and ArchUnit verification in `./gradlew check build`.

## Impact

- **Build & Platforms**: Updates `settings.gradle.kts`, `gradle/libs.versions.toml`, `parent/build.gradle.kts`, and `bom/build.gradle.kts`.
- **New Modules**: Adds `api/` (`org.larpconnect.tayt.api`) and `integration/` (`org.larpconnect.tayt.integration`) applying `tayt-library` **Convention Plugin** quality gates.
- **Updated Application Module**: Replaces the bootstrap stub in `server/` (`org.larpconnect.tayt.server`) with the Spring Boot `4.2.1` **Module Composition Root** and port/actuator configuration.
- **Container & Proxy Assets**: Adds `compose.yaml`, `docker/server/Dockerfile`, `docker/haproxy/haproxy.cfg` (and `Dockerfile` / `500.http` JSON errorfile), plus `.dockerignore`.
- **Documentation**: Updates `README.md` with the seven-module architecture and Docker Compose commands.

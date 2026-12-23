# serving-infrastructure Specification

## Purpose
Defines the self-contained Docker Compose serving stack fronting `:server` with the HAProxy **Front Door Proxy** (including `/actuator/*` edge denial and JSON `500` unavailability fallback) and the `:integration` Cucumber, Testcontainers, and ArchUnit verification suites for **Tayt**.

## Requirements

### Requirement: Self-contained Docker Compose serving stack with Front Door Proxy
The repository SHALL define a self-contained `compose.yaml` (paired with `docker/server/Dockerfile` and `docker/haproxy/`) that builds and launches only the HAProxy **Front Door Proxy** (`haproxy`) and the `:server` container (`server`) on an isolated internal network, publishing only the **Front Door Proxy** ingress port to clients while keeping `:server`'s public API port (`8080`) and **Internal Management Port** (`8081`) unexposed on the host.

#### Scenario: Healthy Compose stack serves 200 UP at /healthz through the Front Door Proxy
- **GIVEN** the `compose.yaml` stack is started from a clean checkout and `:server` reaches a healthy, ready state
- **WHEN** an external client sends `GET /healthz` to the **Front Door Proxy**
- **THEN** the **Front Door Proxy** forwards the request to `:server` and returns HTTP `200` with `Content-Type: application/json` and body `{"status": "UP"}` conforming to `openapi.json`

#### Scenario: Live but unhealthy server returns 500 DOWN through the Front Door Proxy
- **GIVEN** the `compose.yaml` stack is running, `:server`'s **Liveness Probe** on `:8081` remains `UP`, and `:server`'s readiness or health state becomes unhealthy
- **WHEN** an external client sends `GET /healthz` to the **Front Door Proxy**
- **THEN** the **Front Door Proxy** forwards `:server`'s HTTP `500` response with `Content-Type: application/json` and body `{"status": "DOWN"}` conforming to `openapi.json`

### Requirement: Front Door Proxy JSON 500 fallback and internal path denial
The HAProxy **Front Door Proxy** MUST explicitly deny external requests targeting `/actuator` or `/actuator/*`, probe `:server`'s **Liveness Probe** on the **Internal Management Port** (`8081`), and translate proxy-level upstream unavailability (`502`, `503`, `504`) into an HTTP `500` `application/json` response with body `{"status": "DOWN"}` conforming to `openapi.json`.

#### Scenario: Front Door Proxy returns 500 DOWN JSON when the backend server is unreachable
- **GIVEN** `haproxy` is running in the Compose stack while the `server` container is stopped or not yet listening
- **WHEN** an external client sends `GET /healthz` to the **Front Door Proxy**
- **THEN** `haproxy` responds with HTTP `500`, `Content-Type: application/json`, and body `{"status": "DOWN"}` conforming to `openapi.json` rather than an HTML `503` error page

#### Scenario: Front Door Proxy blocks external access to Actuator paths
- **GIVEN** the `compose.yaml` stack is running with both `haproxy` and `server` healthy
- **WHEN** an external client sends a request for `/actuator` or `/actuator/health/liveness` to the **Front Door Proxy**
- **THEN** `haproxy` denies the request at the edge without forwarding it to `:server`

### Requirement: Automated Cucumber acceptance and ArchUnit verification in `:integration`
The `:integration` module MUST contain exclusively Cucumber integration tests and ArchUnit architectural restriction tests, and `./gradlew check` SHALL execute both suites—booting `compose.yaml` via Testcontainers `ComposeContainer` for Cucumber scenarios and verifying structural boundaries via ArchUnit.

#### Scenario: Gradle check executes Cucumber end-to-end healthcheck scenarios against Compose
- **GIVEN** Docker is available on the host executing the build
- **WHEN** `./gradlew :integration:check` (or `./gradlew check`) executes
- **THEN** Testcontainers starts the `compose.yaml` stack and Cucumber verifies healthy `200`, unhealthy-server `500`, unreachable-server `500`, OpenAPI wire conformance, and `/actuator/*` edge denial

#### Scenario: ArchUnit enforces module DAG, configuration isolation, and Testcontainers containment
- **GIVEN** the compiled classes across all **Tayt** Java modules
- **WHEN** the `:integration` ArchUnit suite runs during `./gradlew check`
- **THEN** it verifies **Package-to-Module Parity** (`org.larpconnect.tayt.<module>`), zero package or module cycles, at most one explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** per library module with no sibling `@Import`, `:integration` containing only Cucumber and ArchUnit tests, and zero `org.testcontainers..` usages outside `:integration`

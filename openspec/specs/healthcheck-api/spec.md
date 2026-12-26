# healthcheck-api Specification

## Purpose
Defines the canonical OpenAPI `3.1` contract for `GET /healthz`, real health and readiness evaluation wired from `:api`'s **Module Configuration** into `:server`'s **Module Composition Root**, bidirectional contract drift guards, and **Internal Management Port** isolation for **Liveness Probe** and **Readiness Probe** endpoints in **Tayt**.

## Requirements

### Requirement: Spec-first OpenAPI 3.1 contract for health verification
The `:api` module SHALL package a canonical OpenAPI `3.1` JSON specification (`openapi.json`) defining `GET /healthz` with `application/json` responses for HTTP `200` and HTTP `500`, governed by a closed schema (`additionalProperties: false`) requiring a `status` property constrained to `"UP"` or `"DOWN"` and declaring an optional `X-Trace-Id` header referencing `#/components/schemas/TraceId` (non-zero `^[0-9a-f]{32}$`) alongside security and cache-control headers.

#### Scenario: Healthy response conforms to the OpenAPI 200 contract
- **GIVEN** the canonical `openapi.json` contract is loaded from `:api`
- **WHEN** a `GET /healthz` response returns HTTP `200` with `Content-Type: application/json`, body `{"status": "UP"}`, and an `X-Trace-Id` header matching `^[0-9a-f]{32}$`
- **THEN** OpenAPI wire validation succeeds with zero schema violations

#### Scenario: Unhealthy response conforms to the OpenAPI 500 contract
- **GIVEN** the canonical `openapi.json` contract is loaded from `:api`
- **WHEN** a `GET /healthz` response returns HTTP `500` with `Content-Type: application/json` and body `{"status": "DOWN"}` (with a valid 32-hex `X-Trace-Id` from `:server` or without `X-Trace-Id` from an offline **Front Door Proxy** fallback)
- **THEN** OpenAPI wire validation succeeds with zero schema violations

#### Scenario: Undeclared response fields are rejected by the closed schema
- **GIVEN** the canonical `openapi.json` contract declares `additionalProperties: false` on the health payload schema
- **WHEN** a `GET /healthz` response payload includes an undeclared property alongside `status`
- **THEN** OpenAPI wire validation reports a contract violation

#### Scenario: Malformed X-Trace-Id response headers are rejected by the OpenAPI contract
- **GIVEN** the canonical `openapi.json` contract declares `pattern: "^[0-9a-f]{32}$"` and `not: { const: "00000000000000000000000000000000" }` on `#/components/schemas/TraceId`
- **WHEN** a `GET /healthz` response emits a non-hexadecimal, uppercase, wrong-length, or all-zero `X-Trace-Id` header
- **THEN** OpenAPI wire validation reports a contract violation

### Requirement: Real health evaluation on public GET /healthz
The `:server` application SHALL expose `GET /healthz` on its public API port (`8080`) by wiring `:api`'s explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** into the `:server` **Module Composition Root**, dynamically evaluating registered health contributors and Spring application readiness state on every request, emitting the active `X-Trace-Id` **Correlation ID** header, and never exposing internal component names or stack traces.

#### Scenario: Healthy and ready server reports UP with HTTP 200
- **GIVEN** `:server` has completed startup, all registered health contributors report `UP`, and application readiness state accepts traffic
- **WHEN** a client sends `GET /healthz` to the public API port
- **THEN** `:server` responds with HTTP `200`, `Content-Type: application/json`, `X-Trace-Id` matching `^[0-9a-f]{32}$`, and body `{"status": "UP"}`

#### Scenario: Degraded health contributor causes /healthz to report DOWN with HTTP 500
- **GIVEN** `:server` is running and at least one registered health contributor reports `DOWN` or `OUT_OF_SERVICE`
- **WHEN** a client sends `GET /healthz` to the public API port
- **THEN** `:server` responds with HTTP `500`, `Content-Type: application/json`, `X-Trace-Id` matching `^[0-9a-f]{32}$`, and body `{"status": "DOWN"}`

#### Scenario: Server refusing readiness traffic reports DOWN with HTTP 500
- **GIVEN** `:server` is running and its application readiness state transitions to `REFUSING_TRAFFIC`
- **WHEN** a client sends `GET /healthz` to the public API port
- **THEN** `:server` responds with HTTP `500`, `Content-Type: application/json`, `X-Trace-Id` matching `^[0-9a-f]{32}$`, and body `{"status": "DOWN"}`

### Requirement: Automated OpenAPI contract drift detection
The `:api` test suite MUST enforce bidirectional parity between `openapi.json` and the Spring MVC HTTP surface through both a route-parity check against registered request mappings and wire-level OpenAPI response validation on every HTTP test exchange.

#### Scenario: Route parity succeeds when registered Spring endpoints match openapi.json
- **GIVEN** `:api` registers its public Spring MVC request mappings
- **WHEN** the route-parity check compares registered `(path, method)` pairs against `openapi.json`
- **THEN** every OpenAPI operation has a matching Spring handler and zero undocumented public routes exist

#### Scenario: Route parity fails when an undocumented endpoint is registered
- **GIVEN** a Spring controller registers an HTTP route absent from `openapi.json`
- **WHEN** the route-parity check executes
- **THEN** the test fails identifying the undocumented `(path, method)` route

#### Scenario: Wire validator fails when an HTTP response diverges from openapi.json
- **GIVEN** an HTTP test executes against `:api` with the OpenAPI wire validator attached
- **WHEN** the handler emits an undeclared HTTP status code, wrong media type, or non-conforming JSON body
- **THEN** the test fails with a schema validation error

### Requirement: Internal Management Port isolation for operational probes
The `:server` application SHALL bind Spring Actuator operational endpoints—exposing only the **Liveness Probe** (`/actuator/health/liveness`) and **Readiness Probe** (`/actuator/health/readiness`) health groups—exclusively to a dedicated **Internal Management Port** (`8081`) separate from the public API port (`8080`).

#### Scenario: Liveness and readiness probes respond on the Internal Management Port
- **GIVEN** `:server` is running with public API port `8080` and **Internal Management Port** `8081`
- **WHEN** an internal caller requests `GET /actuator/health/liveness` or `GET /actuator/health/readiness` on port `8081`
- **THEN** `:server` responds with HTTP `200` when the corresponding availability state is healthy

#### Scenario: Public API port does not serve Spring Actuator endpoints
- **GIVEN** `:server` is running with Spring Actuator bound to **Internal Management Port** `8081`
- **WHEN** a caller requests `GET /actuator/health` or `GET /actuator/health/liveness` on public API port `8080`
- **THEN** `:server` does not route the request to any Spring Actuator endpoint

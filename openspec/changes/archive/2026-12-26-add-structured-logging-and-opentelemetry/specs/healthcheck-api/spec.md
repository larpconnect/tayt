## MODIFIED Requirements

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

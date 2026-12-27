## MODIFIED Requirements

### Requirement: Automated OpenAPI contract drift detection
The `:api` and `:server` test suites MUST enforce bidirectional parity between `openapi.json` and the HTTP surface—verifying Spring MVC controller parity against non-ceremony routes in `:api`, combined Spring MVC plus `SecurityFilterChain` ceremony route parity against `100%` of `openapi.json` in `:server`, and wire-level OpenAPI response validation on every HTTP test exchange.

#### Scenario: Route parity succeeds when registered Spring endpoints match openapi.json
- **GIVEN** `:api` registers its public Spring MVC request mappings and `:server` registers its `SecurityFilterChain` ceremony endpoints
- **WHEN** `:api`'s route-parity check compares registered MVC `(path, method)` pairs against non-ceremony `openapi.json` operations and `:server`'s route-parity check compares `(MVC routes ∪ declared SecurityFilterChain ceremony routes)` against `100%` of `openapi.json`
- **THEN** every OpenAPI operation has an exact matching Spring MVC or `SecurityFilterChain` handler and zero undocumented or overlapping public routes exist

#### Scenario: Route parity fails when an undocumented endpoint is registered
- **GIVEN** a Spring controller or `SecurityFilterChain` ceremony descriptor registers an HTTP route absent from `openapi.json` (or omits a declared `openapi.json` route)
- **WHEN** the `:api` or `:server` route-parity check executes
- **THEN** the test fails identifying the undocumented or missing `(path, method)` route

#### Scenario: Wire validator fails when an HTTP response diverges from openapi.json
- **GIVEN** an HTTP test executes against `:api` or `:server` with the OpenAPI wire validator attached
- **WHEN** the Spring MVC controller or `SecurityFilterChain` handler emits an undeclared HTTP status code, wrong media type, missing required header, or non-conforming JSON body
- **THEN** the test fails with a schema validation error

### Requirement: Internal Management Port isolation for operational probes
The `:server` application SHALL bind Spring Actuator operational endpoints—exposing only the **Liveness Probe** (`/actuator/health/liveness`) and **Readiness Probe** (`/actuator/health/readiness`) health groups—exclusively to a dedicated **Internal Management Port** (`8081`) separate from the public API port (`8080`), permitting anonymous read access to those probes under `SecurityFilterChain`.

#### Scenario: Liveness and readiness probes respond on the Internal Management Port
- **GIVEN** `:server` is running with Spring Security active, public API port `8080`, and **Internal Management Port** `8081`
- **WHEN** an unauthenticated internal caller requests `GET /actuator/health/liveness` or `GET /actuator/health/readiness` on port `8081`
- **THEN** `:server`'s `SecurityFilterChain` permits the probe request without requiring a session cookie, returning HTTP `200` when healthy (and HTTP `503` on `/actuator/health/readiness` when degraded) rather than HTTP `401` or `403`

#### Scenario: Public API port does not serve Spring Actuator endpoints
- **GIVEN** `:server` is running with Spring Actuator bound to **Internal Management Port** `8081`
- **WHEN** a caller requests `GET /actuator/health` or `GET /actuator/health/liveness` on public API port `8080`
- **THEN** `:server` does not route the request to any Spring Actuator endpoint

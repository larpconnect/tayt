## MODIFIED Requirements

### Requirement: Automated Cucumber acceptance and ArchUnit verification in `:integration`
The `:integration` module MUST contain exclusively Cucumber integration tests and ArchUnit restriction tests, and `./gradlew check` SHALL execute both suites—booting the four-service `compose.yaml` stack via Testcontainers `ComposeContainer` with per-run `SecureRandom` **Ephemeral Credential** values alongside an in-network hermetic Testcontainers OIDC provider stub and Testcontainers headless Chromium, and verifying Java module boundaries via ArchUnit.

#### Scenario: Gradle check executes Cucumber end-to-end healthcheck scenarios against Compose
- **GIVEN** Docker is available on the host executing the build
- **WHEN** `./gradlew :integration:check` (or `./gradlew check`) executes
- **THEN** Testcontainers generates four distinct per-run database **Ephemeral Credential** values, starts the `compose.yaml` stack (`haproxy`, `frontend`, `server` with pre-launch `:migration`, `database`), and Cucumber verifies healthy `200` across dual-pool `SELECT 1`, migration credential scrubbing from `:server`'s PID 1 environment, PostgreSQL 19+ and PostGIS availability, fail-closed Compose password interpolation, internal-only port bindings across `frontend`, `server`, and `database`, static delivery of `/`, `/manifest.webmanifest`, and `/.well-known/security.txt`, headless Chromium DOM rendering of `"UP"` when healthy and `"DOWN"` when `server` is degraded or stopped, OpenAPI wire conformance, and `/actuator/*` edge denial

#### Scenario: Gradle check executes Cucumber end-to-end OIDC browser sign-in, RLS, and sign-out scenarios
- **GIVEN** Docker is available and `:integration` attaches a hermetic Testcontainers OIDC provider stub with ephemeral RS256 JWKS signing keys to `tayt-internal`
- **WHEN** `./gradlew :integration:check` executes the authentication acceptance scenarios in headless Chromium
- **THEN** Chromium loads the signed-out welcome view at `http://haproxy:8080/`, follows "Sign in with Google" through `/api/auth/login/google` and `/api/auth/callback/google` with PKCE `S256` and `nonce` validation, persists the 3NF–5NF records across `tayt_admin` and `tayt_user` with verified Row-Level Security and schema ACL isolation, renders the distinct signed-in workspace view displaying the **User**'s **Profile** `displayName` and `primaryEmail`, and returns to the signed-out view upon activating "Sign out"

#### Scenario: Gradle check executes Cucumber end-to-end structured JSON logging and trace correlation scenarios against Compose
- **GIVEN** the four-service `compose.yaml` stack is running in `:integration` with `:server`'s `:8081` **Internal Management Port** **Liveness Probe** and **Readiness Probe** reporting `200` behind the HAProxy **Front Door Proxy**
- **WHEN** external clients send requests with and without W3C `traceparent` headers to `/healthz` and `/api/auth/*` (including a request triggering a logged `:server` warning or error response)
- **THEN** `:server` responses carry OpenAPI-valid `X-Trace-Id` **Correlation ID** headers (continuing the caller's 32-hex `traceId` when `traceparent` is supplied and generating a fresh 32-hex `traceId` otherwise), every `:server` log line written to `server` container stdout after pre-launch `:migration` completes parses as a single-line Elastic Common Schema (`ecs`) JSON object with `"service":{"name":"tayt-server"}`, correlated log records contain matching `"traceId"` and 16-hex `"spanId"` fields, and `server` container logs contain zero OTLP collector connection-refused errors

#### Scenario: ArchUnit enforces module DAG, configuration isolation, and Testcontainers containment
- **GIVEN** the compiled classes across all **Tayt** Java modules (`:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:integration`)
- **WHEN** the `:integration` ArchUnit suite runs during `./gradlew check`
- **THEN** it verifies **Package-to-Module Parity** (`org.larpconnect.tayt.<module>`), zero package or module cycles, `:migration` independence from `org.springframework..`, `:api`, `:database`, and `:server`, `:common`, `:api`, `:database`, and `:migration` independence from `org.springframework.security..`, `io.opentelemetry..`, and `io.micrometer.tracing..`, `:api` and `:database` mutual independence beneath `:server`, at most one explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** per library module with no sibling `@Import`, `:integration` containing only Cucumber and ArchUnit tests, and zero `org.testcontainers..` or `org.openqa.selenium..` usages outside `:integration`

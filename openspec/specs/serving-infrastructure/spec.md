# serving-infrastructure Specification

## Purpose
Defines the self-contained Docker Compose serving stack fronting `:server` with the HAProxy **Front Door Proxy** (including `/actuator/*` edge denial and JSON `500` unavailability fallback) and the `:integration` Cucumber, Testcontainers, and ArchUnit verification suites for **Tayt**.

## Requirements

### Requirement: Self-contained Docker Compose serving stack with Front Door Proxy
The repository SHALL define `compose.yaml` (`docker/server/`, `docker/frontend/`, `docker/haproxy/`, `docker/database/`) running `haproxy` (**Front Door Proxy**), `frontend` (**Static Web Tier**), `server` (running pre-launch `:migration` before `:server` with only `TAYT_DATABASE_URL` and fail-closed role passwords in `server.environment`, loading external `/etc/tayt/tayt.yaml` and `/run/secrets/tayt/` when mounted), and `database` on an internal network.

#### Scenario: Healthy Compose stack serves 200 UP at /healthz through the Front Door Proxy
- **GIVEN** the `compose.yaml` stack is started from a clean checkout with `TAYT_DATABASE_SUPERUSER_PASSWORD`, `TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, and `TAYT_DATABASE_USER_PASSWORD` supplied (whether an external `/etc/tayt/tayt.yaml` file is mounted or omitted) and `database`, `frontend`, and `server` complete initialization and pre-launch Flyway `V1`, `V2`, `V3`, `V4`, `V5`, `V6`, and `V7` migrations
- **WHEN** an external client sends `GET /healthz` and `GET /api/auth/session` to the **Front Door Proxy**
- **THEN** the **Front Door Proxy** forwards both requests to `:server`, `:server` verifies `SELECT 1` across both `tayt_user` and `tayt_admin` pools against `database`, `GET /healthz` returns HTTP `200` with `Content-Type: application/json` and body `{"status": "UP"}` conforming to `openapi.json`, and `GET /api/auth/session` returns HTTP `200` conforming to `openapi.json`

#### Scenario: Live but unhealthy server returns 500 DOWN through the Front Door Proxy
- **GIVEN** the `compose.yaml` stack is running, `:server`'s **Liveness Probe** on `:8081` remains `UP`, and either `:server`'s drain/readiness state degrades or the `database` service becomes unreachable
- **WHEN** an external client sends `GET /healthz` to the **Front Door Proxy**
- **THEN** the **Front Door Proxy** forwards `:server`'s HTTP `500` response with `Content-Type: application/json` and body `{"status": "DOWN"}` conforming to `openapi.json`

#### Scenario: Front Door Proxy preserves backend 503 application/problem+json responses on /api/auth/*
- **GIVEN** the `compose.yaml` stack is running with `haproxy` routing `/api/*` to a live `:server` instance
- **WHEN** `:server` returns an intentional HTTP `503` response with `Content-Type: application/problem+json` on `/api/auth/login/google` or `/api/auth/callback/google` (for example, when Google OIDC credentials are unconfigured or the upstream OIDC provider is unavailable)
- **THEN** the **Front Door Proxy** preserves HTTP `503` and the `application/problem+json` body without rewriting the status to `500`, while gateway `502`/`503`/`504` failures without `application/problem+json` continue normalizing to HTTP `500` `{"status": "DOWN"}`

#### Scenario: Compose stack serves the Static Web Tier through the Front Door Proxy even when server is stopped
- **GIVEN** the `compose.yaml` stack is running with `haproxy` and `frontend` healthy, whether `server` is running or stopped
- **WHEN** an external client requests `GET /`, `GET /manifest.webmanifest`, or `GET /.well-known/security.txt` through the **Front Door Proxy**
- **THEN** the **Front Door Proxy** forwards those requests to `frontend` and returns HTTP `200` with the compiled HTML shell, `application/manifest+json` web manifest, and `text/plain` security disclosure respectively, while `frontend`, `server`, and `database` publish zero ports to the host

### Requirement: Front Door Proxy JSON 500 fallback and internal path denial
The HAProxy **Front Door Proxy** MUST deny external requests targeting `/actuator` or `/actuator/*`, route `/healthz`, `/api`, and `/api/*` to `:server` (probed via `:8081` **Liveness Probe**) with HTTP `500` `{"status": "DOWN"}` JSON fallback on backend unavailability, and route all other paths to `frontend` (probed via `:8081` `/healthz` and preserving HTTP `404` on unmapped paths).

#### Scenario: Front Door Proxy returns 500 DOWN JSON when the backend server is unreachable
- **GIVEN** `haproxy` and `frontend` are running in the Compose stack while the `server` container is stopped or not yet listening
- **WHEN** an external client sends `GET /healthz` and `GET /` to the **Front Door Proxy**
- **THEN** `haproxy` responds to `GET /healthz` with HTTP `500`, `Content-Type: application/json`, and body `{"status": "DOWN"}` conforming to `openapi.json` rather than an HTML `503` error page, and responds to `GET /` with HTTP `200` `text/html` from `frontend`

#### Scenario: Front Door Proxy blocks external access to Actuator paths
- **GIVEN** the `compose.yaml` stack is running with `haproxy`, `frontend`, and `server` healthy
- **WHEN** an external client sends a request for `/actuator` or `/actuator/health/liveness` (including encoded or traversal variants) to the **Front Door Proxy**
- **THEN** `haproxy` denies the request at the edge with HTTP `403` without forwarding it to `:server` or `frontend`

#### Scenario: Unmapped non-API paths return HTTP 404 through the Front Door Proxy
- **GIVEN** the `compose.yaml` stack is running with `haproxy` and `frontend` healthy
- **WHEN** an external client sends `GET /nonexistent` to the **Front Door Proxy**
- **THEN** `haproxy` routes the request to `frontend` and returns HTTP `404` without falling back to `{"status": "DOWN"}` or rewriting to `index.html`

### Requirement: Automated Cucumber acceptance and ArchUnit verification in `:integration`
The `:integration` module MUST contain exclusively Cucumber integration tests and ArchUnit restriction tests, and `./gradlew check` SHALL execute both suites—booting `compose.yaml` via Testcontainers `ComposeContainer` with per-run **Ephemeral Credential** values alongside a hermetic OIDC stub (configured on `:server` via mounted `/etc/tayt/tayt.yaml` and `/run/secrets/tayt/`) and headless Chromium, plus ArchUnit module and configuration checks.

#### Scenario: Gradle check executes Cucumber end-to-end healthcheck scenarios against Compose
- **GIVEN** Docker is available on the host executing the build
- **WHEN** `./gradlew :integration:check` (or `./gradlew check`) executes
- **THEN** Testcontainers generates four distinct per-run database **Ephemeral Credential** values, starts the `compose.yaml` stack (`haproxy`, `frontend`, `server` with pre-launch `:migration`, `database`), and Cucumber verifies healthy `200` across dual-pool `SELECT 1`, migration credential scrubbing from `:server`'s PID 1 environment, PostgreSQL 19+ and PostGIS availability, fail-closed Compose password interpolation, internal-only port bindings across `frontend`, `server`, and `database`, static delivery of `/`, `/manifest.webmanifest`, and `/.well-known/security.txt`, headless Chromium DOM rendering of `"UP"` when healthy and `"DOWN"` when `server` is degraded or stopped, OpenAPI wire conformance, and `/actuator/*` edge denial

#### Scenario: Gradle check executes Cucumber end-to-end OIDC browser sign-in, RLS, and sign-out scenarios
- **GIVEN** Docker is available and `:integration` attaches a hermetic Testcontainers OIDC provider stub with ephemeral RS256 JWKS signing keys to `tayt-internal` and mounts an external `/etc/tayt/tayt.yaml` configuration file (`tayt.public-base-url`, `tayt.auth.google.client-id`, `tayt.auth.google.issuer-uri`, `tayt.admin.bootstrap-emails`, and `tayt.studios.registration.*`) plus a `/run/secrets/tayt/tayt.auth.google.client-secret` secret file into `server`
- **WHEN** `./gradlew :integration:check` executes the authentication, onboarding, **Profile**, and **Studio** onboarding acceptance scenarios in headless Chromium and over HTTP
- **THEN** `:server` loads its external YAML and `configtree` secret configuration without OAuth passthrough variables in `compose.yaml`, Chromium loads the signed-out welcome view at `http://haproxy:8080/`, follows "Sign in with Google" through `:server`'s `SecurityFilterChain` `/api/auth/login/google` and `/api/auth/callback/google` ceremonies with PKCE `S256` and `nonce` validation, records `FACTOR_AUTHORIZATION_CODE` in `tayt_admin.user_session_factors` alongside `tayt_admin.user_sessions`, reconciles `tayt.admin.bootstrap-emails` into `tayt_admin.instance_admins`, lands first-time **Users** on the post-authentication onboarding view (`onboardingCompleted: false`), enforces `XSRF-TOKEN` / `X-XSRF-TOKEN` SPA CSRF and `Origin` / `Sec-Fetch-Site` protections across mutating endpoints, persists onboarding completion, optional `1:0..1` **Profile** projections, 3NF–5NF **Studio** rows (`tayt_user.studios`, `tayt_user.studio_descriptions`, `tayt_user.studio_admins`), `tayt_admin.studio_invites`, and `tayt_admin.studio_requests` (verifying own-row `tayt_user` RLS on requester-visible tables and complete `tayt_user` permission denial on `reserved_studio_aliases`, moderator actor tables, and `studio_request_private_rejection_reasons`), verifies **Studio** onboarding across all four modes (`ADMIN_ONLY`, `INVITE_ONLY`, `ADMIN_APPROVAL`, and `SELF_SERVE`—including `/#invite=<token>` magic-link redemption, cross-table `PENDING` **Alias** reservation and release on `:cancel`/`:reject`, `max-open-requests-per-user` and combined ownership caps, `:approve` **Studio** materialization, dual-reason `:reject` privacy, per-**User** ownership quotas, **Instance Admin** `ownerEmail` assignment, non-UUID `[a-z]` kebab-case **Alias** validation, and dual UUIDv4 `public_id`/**Alias** `GET /api/v1/studios/{studio}` resolution), validates templated `/api/v1/*` OpenAPI wire responses, and returns to the signed-out view upon activating "Sign out"

#### Scenario: Gradle check executes Cucumber end-to-end structured JSON logging and trace correlation scenarios against Compose
- **GIVEN** the four-service `compose.yaml` stack is running in `:integration` with `:server`'s `:8081` **Internal Management Port** **Liveness Probe** and **Readiness Probe** reporting `200` behind the HAProxy **Front Door Proxy**
- **WHEN** external clients send requests with and without W3C `traceparent` headers to `/healthz`, `/api/auth/*`, and `/api/v1/*` (including a request triggering a logged `:server` warning or error response)
- **THEN** `:server` responses carry OpenAPI-valid `X-Trace-Id` **Correlation ID** headers (continuing the caller's 32-hex `traceId` when `traceparent` is supplied and generating a fresh 32-hex `traceId` otherwise), every `:server` log line written to `server` container stdout after pre-launch `:migration` completes parses as a single-line Elastic Common Schema (`ecs`) JSON object with `"service":{"name":"tayt-server"}`, correlated log records contain matching `"traceId"` and 16-hex `"spanId"` fields, and `server` container logs contain zero OTLP collector connection-refused errors

#### Scenario: ArchUnit enforces module DAG, configuration isolation, and Testcontainers containment
- **GIVEN** the compiled classes across all **Tayt** Java modules (`:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:integration`)
- **WHEN** the `:integration` ArchUnit suite runs during `./gradlew check`
- **THEN** it verifies **Package-to-Module Parity** (`org.larpconnect.tayt.<module>`), zero package or module cycles, `:migration` independence from `org.springframework..`, `:api`, `:database`, and `:server`, `:common`, `:database`, and `:migration` independence from `org.springframework.security..` (while allowing `org.springframework.security..` in `:api` and `:server`), `:common`, `:api`, `:database`, and `:migration` independence from `io.opentelemetry..` and `io.micrometer.tracing..`, `:api` and `:database` mutual independence beneath `:server`, at most one explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** per library module with no sibling `@Import`, zero `@Value` or `@ConfigurationPropertiesScan` annotations across production classes, `:integration` containing only Cucumber and ArchUnit tests, and zero `org.testcontainers..` or `org.openqa.selenium..` usages outside `:integration`

# Tayt

[![CI](https://github.com/larpconnect/tayt/actions/workflows/ci.yml/badge.svg)](https://github.com/larpconnect/tayt/actions/workflows/ci.yml)

**Tayt**, also called **Skein**, is a multi-module Java 25 LTS and Gradle project built around centralized dependency governance, strict static analysis, and automated verification gates.

## Prerequisites

- **Java 25 LTS**: Installed locally or auto-provisioned via Gradle's Foojay toolchain resolver, invoked through the pinned Gradle wrapper (`./gradlew`, Gradle `9.9.4`).
- **Node.js 26 LTS (`:frontend`)**: Auto-provisioned by Gradle (`tayt-frontend` **Convention Plugin**) during `:frontend` tasks; no manual global Node installation is required.
- **Docker and Docker Compose**: Required to run the local **Front Door Proxy** (`haproxy`), Caddy **Static Web Tier** (`frontend`), `server` (running pre-launch `:migration` before `:server`), and PostgreSQL 19 + PostGIS `database` serving stack (`docker compose up --build`) and to execute `:integration` Testcontainers `ComposeContainer`, hermetic OIDC provider stub, and headless Chromium acceptance tests during `./gradlew check` and `./gradlew check build`.

## Build Architecture

### Ten-Module Layout

Shared **Convention Plugins** (`tayt-common`, `tayt-platform`, `tayt-library`, `tayt-application`, `tayt-frontend`) live in the `build-logic` included build and consume dependency versions from the centralized `gradle/libs.versions.toml` **Version Catalog**.

Each Java module enforces **Package-to-Module Parity** under `org.larpconnect.tayt.<module>` and JSpecify **Null-Marked** defaults via `package-info.java`:

| Module | Convention Plugin | Top-Level Package | Role |
| --- | --- | --- | --- |
| `:parent` | `tayt-platform` | *(none — Java Platform)* | Imports external BOMs (`junit-bom`, `spring-boot-dependencies`, `cucumber-bom`, `testcontainers-bom`) and constrains external dependencies (`assertj-core`, `slf4j-api`, `guava`, `jspecify`, `json-schema-validator`, `archunit-junit6`) with no bytecode. |
| `:bom` | `tayt-platform` | *(none — Java Platform)* | Imports `:parent` and constrains internal Java modules (`:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:integration`) with no bytecode. |
| `:test` | `tayt-library` | `org.larpconnect.tayt.test` | Shared unit-test support library exposing JUnit 6, AssertJ, Mockito, JSpecify, and Logback (`logback-classic` + plain-text `test/src/main/resources/logback-test.xml`) APIs (excluding Testcontainers). |
| `:common` | `tayt-library` | `org.larpconnect.tayt.common` | Shared Spring-free core library exposing SLF4J, Guava, JSpecify APIs, RFC 9562 UUIDv7/UUIDv4 generators and typed identifier records (`UserId`, `PublicUserId`), and SHA-256 / Base64URL token primitives. |
| `:api` | `tayt-library` | `org.larpconnect.tayt.api` | Canonical OpenAPI `3.1` contract (`openapi.json`), Java 25 `record` DTOs, `TaytAuthenticatedPrincipal`, `AuthCeremonyRoutes` metadata, `GET /healthz`, `GET /api/auth/session`, and Google AIP-aligned `/api/v1/*` (`GET` / `PATCH /api/v1/users/{user}/profile`, `POST /api/v1/users/{user}:completeOnboarding`, `GET /api/v1/pronounPresets`, `GET /api/v1/pronounPresets/{pronounPreset}`) controllers consuming `@AuthenticationPrincipal`, port interfaces, OTel-free `ApiTraceIdFilter` (`X-Trace-Id` **Correlation ID**), `ApiMutationGuardFilter`, explicit `ApiModuleConfiguration` **Module Configuration**, and split MVC OpenAPI drift guards. |
| `:database` | `tayt-library` | `org.larpconnect.tayt.database` | Explicit `DatabaseModuleConfiguration` **Module Configuration**, dual lazy runtime Hikari `DataSource` pools and `JdbcClient` beans (`@Primary` `tayt_user` and `@AdminDatabase` `tayt_admin`), dual `TransactionTemplate` runners (`UserRlsTransactionRunner` applying transaction-local `tayt.current_user_id` and `AdminTransactionRunner`), explicitly schema-qualified auth/session/factor, onboarding-completion, pronoun-preset, and userland RLS **Profile** JDBC repositories, dual-pool `SELECT 1` JDBC health probe and indicator, and focused Spring JDBC / HikariCP / PostgreSQL driver dependencies (Spring-Security-free). |
| `:migration` | `tayt-application` | `org.larpconnect.tayt.migration` | Standalone Spring-free Java 25 Flyway CLI (`MigrationApplication`) running versioned SQL migrations (`classpath:db/migration`, including `V1` baseline, `V2` 3NF–5NF `tayt_user` RLS + `tayt_admin` OIDC/session tables, `V3__add_profile_details_and_onboarding.sql`, and `V4__add_user_session_factors.sql` persisting `tayt_admin.user_session_factors` factor authority timestamps) as non-superuser owner role `tayt` (`tayt.flyway_schema_history`) prior to launching `:server`. |
| `:server` | `tayt-application` | `org.larpconnect.tayt.server` | Spring Boot `4.2.1` + Spring Security 7 **Module Composition Root** (`ServerApplication`, `TaytSecurityConfiguration`) on Java 25 virtual threads, composing `:api` and `:database` across the ten-module layout with dual-pool runtime connections (`tayt_user` userland and `tayt_admin` administration), implementing a stateless `SecurityFilterChain` (zero `HttpSession`) with hashed `tayt_admin` `SecurityContextRepository` + `AuthorizationRequestRepository` SPIs, `http.csrf(csrf -> csrf.spa())` (`XSRF-TOKEN` / `X-XSRF-TOKEN`) + same-origin checks, `http.oauth2Login(...)` Google OIDC ceremonies (`GET /api/auth/login/google`, `GET /api/auth/callback/google`), `http.logout(...)` (`POST /api/auth/logout`), `/api/v1/*` **Profile**/onboarding orchestration with bounded `Caffeine` pronoun-preset caching, emitting single-line Elastic Common Schema (`ecs`) JSON logs with quiet-by-default in-process OpenTelemetry tracing (`spring-boot-starter-opentelemetry`), serving public API routes on `:8080`, and isolating anonymous Actuator **Liveness Probe** and **Readiness Probe** endpoints on **Internal Management Port** `:8081`. |
| `:frontend` | `tayt-frontend` | *(none — TypeScript / SolidJS)* | SolidJS 2.0, TypeScript, Vite 8, and TailwindCSS v4 web **App** shell displaying live `GET /healthz` status and distinct signed-out welcome, post-login onboarding, and signed-in workspace (with inline **Profile** editing) views driven by `/api/auth/*` and `/api/v1/*` (reading `XSRF-TOKEN` and echoing `X-XSRF-TOKEN` on mutating `POST` and `PATCH` requests), PWA `manifest.webmanifest` scaffolding, RFC 9116 `/.well-known/security.txt`, OpenAPI TypeScript contract types (`openapi-schema.d.ts`), and Vitest coverage gates; excluded from `:bom` **Java Platform** constraints. |
| `:integration` | `tayt-library` | `org.larpconnect.tayt.integration` | Exclusive home of ArchUnit structural boundary tests and Cucumber + Testcontainers `ComposeContainer` + hermetic RS256 OIDC provider stub + headless Chromium end-to-end acceptance suites (zero production classes beyond `package-info.java`). |

### Automated Verification Gates

Running `./gradlew check` enforces:

- **Spotless**: Google Java Format (100-character line wrapping) for `.java` files, Biome formatting for `:frontend` (`.ts`, `.tsx`, `.mjs`, `.css`, `.json`, `.webmanifest`), HTML whitespace normalization, and consistent formatting for `*.gradle.kts` scripts.
- **Checkstyle**: Google Java Style rules plus repository metric limits (`100` char lines, `500` file SLOC, `50` method SLOC, `10` cyclomatic complexity, `200` NPath complexity) with zero warnings allowed (`maxWarnings = 0`).
- **ErrorProne + NullAway**: Compile-time static bug detection and JSpecify **Null-Marked** enforcement across both main and test sources under `org.larpconnect.tayt`.
- **SpotBugs + FindSecBugs**: Bytecode and security static analysis at `Effort.MAX` with XML and HTML reports.
- **JUnit 6 + JaCoCo**: Unit tests on JUnit Platform with XML/HTML coverage reports and minimum thresholds of **85% line coverage** and **90% branch coverage**.
- **Frontend Verification (`:frontend`)**: OpenAPI TypeScript contract drift verification (`verifyOpenApiTypes` against `api/src/main/resources/openapi/openapi.json`), strict TypeScript typechecking (`tsc --noEmit`), Biome static lint (`biome lint`), and Vitest unit/DOM tests enforcing minimum **85% line coverage** and **90% branch coverage** (`frontend/build/reports/vitest-coverage`).
- **OpenAPI Drift Guards (`:api`, `:server` & `:integration`)**: Split route-parity verification (`:api` Spring MVC routes vs. non-ceremony `openapi.json`; `:server` combined MVC + `SecurityFilterChain` ceremony routes vs. `100%` of `openapi.json` with zero overlap) and templated JSON Schema 2020-12 wire validation against `openapi.json`.
- **ArchUnit & Cucumber Compose + OIDC + Chromium Acceptance (`:integration`)**: Structural boundary enforcement (**Package-to-Module Parity**, acyclic dependencies, Spring-free `:migration` isolation, `org.springframework.security..` exclusion from `:common`, `:database`, and `:migration`, `io.opentelemetry..` and `io.micrometer.tracing..` exclusion from `:common`, `:api`, `:database`, and `:migration`, explicit **Module Configuration**, Testcontainers and Selenium containment) and end-to-end four-service Docker Compose HTTP, ECS JSON structured logging and `X-Trace-Id` **Correlation ID** tracing, hermetic OIDC browser sign-in, SPA CSRF (`XSRF-TOKEN` / `X-XSRF-TOKEN`) enforcement, `tayt_admin.user_session_factors` persistence, first-time onboarding, **Profile** editing, RLS/ACL boundary, sign-out, and headless Chromium verification.

## Common Commands

Verify the pinned Gradle wrapper version:

```bash
./gradlew --version
```

Run all formatting, static analysis, unit test, coverage, frontend, and `:integration` verification checks:

```bash
./gradlew check
```

Build and verify all ten modules (equivalent to CI):

```bash
./gradlew check build
```

Auto-format Java sources, frontend files (Biome), and Kotlin Gradle build scripts:

```bash
./gradlew spotlessApply
```

Verify and build the `:frontend` web bundle (auto-provisions Node.js 26 LTS):

```bash
./gradlew :frontend:check
./gradlew :frontend:build
./gradlew :frontend:spotlessApply
```

Build the `:migration` CLI distribution:

```bash
./gradlew :migration:installDist
```

Run the standalone `:migration` Flyway CLI locally (reads `TAYT_DATABASE_URL`, `TAYT_DATABASE_MIGRATION_USERNAME` defaulting to `tayt`, and required non-blank `TAYT_DATABASE_MIGRATION_PASSWORD`):

```bash
./gradlew :migration:run
```

Build the `:server` application distribution:

```bash
./gradlew :server:installDist
```

Run the Spring Boot `:server` locally (public API on `:8080`, Actuator **Liveness Probe** and **Readiness Probe** endpoints on **Internal Management Port** `:8081`):

```bash
./gradlew :server:run
```

### Local Serving Stack

Generate and export four distinct **Ephemeral Credential** passwords (all four are required — `compose.yaml` fails closed if any variable is unset or empty, with no committed fallback passwords), then build and start the HAProxy **Front Door Proxy** (`:8080`), read-only unprivileged Caddy **Static Web Tier** (`frontend`), `server`, and PostgreSQL 19 + PostGIS `database` on the isolated internal bridge network (keeping `frontend:8080`, `frontend:8081`, `server:8080`, `server:8081`, and `database:5432` private):

- `TAYT_DATABASE_SUPERUSER_PASSWORD`: Cluster superuser (`postgres`) password, passed exclusively to `database` and never exposed to `server`.
- `TAYT_DATABASE_MIGRATION_PASSWORD`: Non-superuser `tayt` database-owner password used by pre-launch `:migration` to run Flyway SQL migrations (`V1`, `V2`, and `V3__add_profile_details_and_onboarding.sql`).
- `TAYT_DATABASE_ADMIN_PASSWORD`: Non-superuser `tayt_admin` password used by `:server`'s secondary administration `DataSource` pool.
- `TAYT_DATABASE_USER_PASSWORD`: Non-superuser `tayt_user` password used by `:server`'s primary userland `DataSource` pool.

On startup, the `server` container entrypoint executes `:migration` to completion as role `tayt` before `:server` starts (aborting container startup on migration failure), scrubs all `TAYT_DATABASE_MIGRATION_*` variables (`TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_MIGRATION_USERNAME`, `TAYT_DATABASE_MIGRATION_CONNECT_RETRIES`, and `TAYT_DATABASE_MIGRATION_CONNECT_RETRY_INTERVAL_SECONDS`), and `exec`s `:server` as PID 1 connected solely through the `tayt_user` and `tayt_admin` runtime pools.

#### Optional Google OIDC Sign-In Configuration

The serving stack boots cleanly without Google OAuth credentials: when `TAYT_AUTH_GOOGLE_CLIENT_ID` or `TAYT_AUTH_GOOGLE_CLIENT_SECRET` is unset or empty, `GET /healthz` still reports `200 UP`, `GET /api/auth/session` reports `{"authenticated":false,"googleLoginEnabled":false}`, and `GET /api/auth/login/google` fails closed with HTTP `503` (`application/problem+json`).

To enable live Google OIDC sign-in, configure a Google Cloud OAuth 2.0 Web Application client with authorized redirect URI `<TAYT_PUBLIC_BASE_URL>/api/auth/callback/google` (by default `http://localhost:8080/api/auth/callback/google`) and export the optional environment variables before running `docker compose up --build`:

- `TAYT_AUTH_GOOGLE_CLIENT_ID`: Optional Google OAuth 2.0 client ID.
- `TAYT_AUTH_GOOGLE_CLIENT_SECRET`: Optional Google OAuth 2.0 client secret.
- `TAYT_AUTH_GOOGLE_ISSUER_URI`: Optional OIDC issuer override (defaults to `https://accounts.google.com` inside `:server`; overridden in `:integration` for the hermetic OIDC stub).
- `TAYT_PUBLIC_BASE_URL`: Public origin used to build the OAuth callback redirect URI, cookie `Secure` flag (`https://` origins), and same-origin mutation checks (`POST /api/auth/logout`, `PATCH /api/v1/users/{user}/profile`, and `POST /api/v1/users/{user}:completeOnboarding`; defaults to `http://localhost:8080` in `compose.yaml`).

> If you have a pre-existing local PostgreSQL volume initialized before the three-role bootstrap was added, reset it once with `docker compose down -v` before starting the stack so PostgreSQL runs `/docker-entrypoint-initdb.d/` on a fresh volume.

```bash
export TAYT_DATABASE_SUPERUSER_PASSWORD="$(openssl rand -base64 32)"
export TAYT_DATABASE_MIGRATION_PASSWORD="$(openssl rand -base64 32)"
export TAYT_DATABASE_ADMIN_PASSWORD="$(openssl rand -base64 32)"
export TAYT_DATABASE_USER_PASSWORD="$(openssl rand -base64 32)"

# Optional — omit to boot cleanly with Google sign-in disabled:
# export TAYT_AUTH_GOOGLE_CLIENT_ID="<your-google-client-id>"
# export TAYT_AUTH_GOOGLE_CLIENT_SECRET="<your-google-client-secret>"
# export TAYT_PUBLIC_BASE_URL="http://localhost:8080"

docker compose up --build
```

Open the **Skein** web **App** in a browser at `http://localhost:8080/` (which loads the static shell from `frontend`, polls `/healthz` in `<header>` even when `server` is stopped or degraded, and queries `GET /api/auth/session` when healthy):

- **Signed-out welcome view**: Rendered when unauthenticated, welcoming visitors to **Skein** and showing a **Sign in with Google** link targeting `/api/auth/login/google` when Google credentials are configured (or a configuration notice when disabled).
- **First-time onboarding view**: After completing Google OIDC sign-in and receiving an `HttpOnly; SameSite=Lax` session cookie (`tayt_session`), if `GET /api/auth/session` reports `onboardingCompleted: false`, `/` presents the onboarding workflow pre-filled with the **User**'s display name, eight seeded pronoun quick-pick chips (`he/him`, `she/her`, `they/them`, `she/they`, `he/they`, `xe/xem/xyr`, `ask`, `any`) loaded from `GET /api/v1/pronounPresets` alongside custom free-text pronoun input, an optional multi-line background bio, and a **Sign out** control. Submitting **Complete setup** calls `POST /api/v1/users/me:completeOnboarding` and transitions into the signed-in workspace.
- **Signed-in workspace view**: Once `onboardingCompleted: true`, `/` loads the **User**'s **Profile** from `GET /api/v1/users/me/profile` and displays their display name, primary email, optional pronouns, and optional multi-line background bio alongside an inline **Edit profile** editor saving changes (or clearing optional fields) via `PATCH /api/v1/users/me/profile?updateMask=displayName,pronouns,background` and a **Sign out** button calling `POST /api/auth/logout` to revoke the database session and return to the signed-out welcome view.

Verify `GET /healthz` (which evaluates dual-pool database connectivity via `SELECT 1` on both `tayt_user` and `tayt_admin` pools alongside application readiness), `GET /api/auth/session`, `/api/v1/*`, and static metadata endpoints through the **Front Door Proxy**:

```bash
curl -i http://localhost:8080/healthz
curl -i http://localhost:8080/api/auth/session
curl -i http://localhost:8080/manifest.webmanifest
curl -i http://localhost:8080/.well-known/security.txt

# Authenticated /api/v1/* examples (returns 401 without an active tayt_session cookie):
curl -i -b "tayt_session=<session-token>" http://localhost:8080/api/v1/users/me/profile
curl -i -b "tayt_session=<session-token>" http://localhost:8080/api/v1/pronounPresets

# Mutating requests (POST /api/auth/logout, PATCH /api/v1/users/{user}/profile,
# POST /api/v1/users/{user}:completeOnboarding) require the XSRF-TOKEN cookie from
# GET /api/auth/session echoed in the X-XSRF-TOKEN header (alongside Origin/Sec-Fetch-Site):
curl -i -X POST \
  -H "Origin: http://localhost:8080" \
  -H "X-XSRF-TOKEN: <xsrf-token>" \
  -b "tayt_session=<session-token>; XSRF-TOKEN=<xsrf-token>" \
  http://localhost:8080/api/auth/logout
```

Expected responses through HAProxy:

- Web shell (`/`, `/manifest.webmanifest`, `/.well-known/security.txt`): HTTP `200` served by Caddy (`frontend`), even while `server` is stopped.
- Unknown non-API paths (e.g., `/nonexistent`): HTTP `404` returned by Caddy (`frontend`) without rewriting to `index.html`.
- `GET /healthz` healthy: HTTP `200` with `Content-Type: application/json` and body `{"status":"UP"}`.
- `GET /healthz` degraded, database unreachable, or backend unavailable (and `/api/*` when `server` is unavailable): HTTP `500` with `Content-Type: application/json` and body `{"status":"DOWN"}`.
- `GET /api/auth/session`: HTTP `200` with `Content-Type: application/json` returning `{"authenticated":false,"googleLoginEnabled":...}` when signed out (never `401`) or `{"authenticated":true,"googleLoginEnabled":...,"user":{"id":"<uuid-v4>","displayName":"...","primaryEmail":"...","onboardingCompleted":false}}` when holding a valid `tayt_session` cookie, and emitting a non-`HttpOnly` `XSRF-TOKEN` (`Path=/; SameSite=Lax`, `Secure` on HTTPS) cookie for subsequent SPA mutations.
- `GET /api/auth/login/google`: HTTP `302` redirect to the configured OIDC authorization endpoint with PKCE (`S256`), `state`, and `nonce`, or HTTP `503` `application/problem+json` when Google OIDC credentials are not configured.
- `GET /api/auth/callback/google`: Single-use OIDC callback exchanging `code` + PKCE verifier, validating the RS256 JWKS-signed ID Token (`nonce`, `email_verified = true`), issuing `tayt_session` with persisted `FACTOR_AUTHORIZATION_CODE` factor metadata in `tayt_admin.user_session_factors`, and redirecting HTTP `302` to `/` (or `400` / `401` / `409` / `503` `application/problem+json` on failure).
- `POST /api/auth/logout`: SPA CSRF (`XSRF-TOKEN` cookie + `X-XSRF-TOKEN` header) and same-origin (`Origin` / `Sec-Fetch-Site`) protected session revocation (missing/invalid CSRF or cross-site requests return HTTP `403` `application/problem+json`) deleting the session hash from `tayt_admin.user_sessions` (cascading `tayt_admin.user_session_factors`), expiring the session and CSRF cookies, and returning HTTP `204`.
- `GET /api/v1/users/{user}/profile`: Authenticated Google AIP-156 singleton read accepting `users/me` or the signed-in **User**'s UUIDv4 `public_id` (returning `400` on invalid syntax, `401` when unauthenticated, and `403` for another **User**'s ID) and always canonicalizing `name` to `users/<uuid-v4>/profile` (`{"name":"users/<uuid-v4>/profile","displayName":"...","pronouns":"...","background":"...","updateTime":"..."}`, omitting unset optional fields).
- `PATCH /api/v1/users/{user}/profile`: Authenticated SPA CSRF (`XSRF-TOKEN` / `X-XSRF-TOKEN`) and same-origin (`Origin` / `Sec-Fetch-Site`) partial **Profile** update accepting `users/me` or the signed-in **User**'s UUIDv4 `public_id` and optional comma-separated AIP-161 `updateMask` query parameter (`displayName`, `pronouns`, `background`, or `*`). Omitting `updateMask` updates populated non-empty body fields; an empty `updateMask` is a no-op; listing `pronouns` or `background` in `updateMask` with an omitted or blank value clears it. Returns the canonical `Profile` resource without altering onboarding completion state.
- `POST /api/v1/users/{user}:completeOnboarding`: Authenticated SPA CSRF (`XSRF-TOKEN` / `X-XSRF-TOKEN`) and same-origin (`Origin` / `Sec-Fetch-Site`) idempotent AIP-136 custom method accepting `users/me` or the signed-in **User**'s UUIDv4 `public_id` and body `{"profile":{...},"updateMask":"..."}` (`updateMask` optional), atomically applying initial **Profile** updates and recording `tayt_admin.user_onboarding_completions` (preserving the original `completeTime` on retries), and returning `{"profile":{"name":"users/<uuid-v4>/profile",...},"completeTime":"..."}`.
- `GET /api/v1/pronounPresets`: Authenticated AIP-132 / AIP-158 paginated catalog returning curated pronoun presets in deterministic sort order (`pageSize` optional, defaulting to `50` and capped at `100`; opaque `pageToken` optional) as `{"pronounPresets":[{"name":"pronounPresets/<uuid-v7>","displayName":"he/him"},...],"nextPageToken":"..."}`.
- `GET /api/v1/pronounPresets/{pronounPreset}`: Authenticated AIP-131 single-preset lookup by RFC 9562 UUIDv7 identifier returning `{"name":"pronounPresets/<uuid-v7>","displayName":"..."}` (`400` on invalid UUIDv7, `401` when unauthenticated, `404` when absent).
- Internal Actuator paths (`/actuator` and `/actuator/*`): denied at the edge with HTTP `403`.
- All live `:server` responses (including `/healthz`, `/api/auth/*`, `/api/v1/*`, and sanitized `4xx` / `5xx` `application/problem+json` errors) include an `X-Trace-Id` **Correlation ID** header carrying the active 32-character lowercase hexadecimal W3C `traceId` (omitted on offline HAProxy synthetic `500` `{"status":"DOWN"}` fallbacks).

#### Structured Logging, OpenTelemetry, and Trace Correlation

- **Production ECS JSON stdout (`:server`)**: `server/src/main/resources/logback-spring.xml` and `server/src/main/resources/application.properties` (`logging.structured.format.console=ecs`) emit single-line Elastic Common Schema (`ecs`) JSON records to standard output (`@timestamp`, `ecs.version`, `service.name` = `"tayt-server"`, `log.*`, `process.*`, structured `error.*`, SLF4J fluent key-values, and SLF4J MDC `traceId` / `spanId`). In Docker Compose, `docker/server/entrypoint.sh` runs Spring-free `:migration` (`migration/src/main/resources/logback.xml`) first, producing a brief plain-text Flyway preamble before `exec`-ing `:server`'s ECS JSON stream.
- **Plain-text test logging (`:test`)**: `:test` exposes `ch.qos.logback:logback-classic` and packages `test/src/main/resources/logback-test.xml`, providing human-readable plain-text console output (with `[<traceId>-<spanId>]`, `[<traceId>]`, or `[<spanId>]` when MDC is populated) across all unit, slice, and `:integration` test JVMs while `verifyNoTestLogbackInRuntimeDist` guarantees exclusion from `:server` and `:migration` runtime distributions (`:server:installDist` and `:migration:installDist`).
- **Quiet-by-default in-process OpenTelemetry (`:server`)**: `:server` wires first-party `spring-boot-starter-opentelemetry` with `management.observations.conventions=open-telemetry`, `management.opentelemetry.tracing.sampler=trace-id-ratio` (`1.0` default), W3C-only inbound consumption (`management.tracing.propagation.consume=w3c`), baggage disabled (`management.tracing.baggage.enabled=false`), and async MDC propagation via Spring Boot's auto-configured `ContextPropagatingTaskDecorator` (`spring.task.execution.propagate-context=true`). External OIDC identity-provider calls use isolated `RestClient` instances so caller `traceparent`/`tracestate` headers never leak across external trust boundaries. All OTLP network exporters are disabled by default in `server/src/main/resources/application.properties` (`TAYT_OTEL_SAMPLING_PROBABILITY=1.0`, `TAYT_OTEL_TRACING_EXPORT_ENABLED=false`, `TAYT_OTEL_METRICS_EXPORT_ENABLED=false`, `TAYT_OTEL_LOGGING_EXPORT_ENABLED=false`) so standalone Alpha and Compose runs emit zero collector connection errors.
- **Correlating HTTP responses with `docker compose logs server`**: Every live `:server` HTTP response echoes its active `traceId` via `X-Trace-Id`, allowing operators to match client requests directly against `traceId` and `spanId` fields in `server` container ECS JSON logs:

```bash
# Inspect the generated X-Trace-Id response header on a live request:
curl -i http://localhost:8080/healthz

# Or send a W3C traceparent header to continue a trace across HAProxy and :server:
curl -i \
  -H "traceparent: 00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01" \
  http://localhost:8080/api/auth/login/google

# Correlate the echoed X-Trace-Id with single-line ECS JSON traceId / spanId fields:
docker compose logs server | grep "4bf92f3577b34da6a3ce929d0e0e4736"
```

Stop and remove the local serving stack:

```bash
docker compose down
```

## Further Reading

- [System Design](DESIGN.md)
- [Business Glossary](glossary/business.md)
- [Technical Glossary](glossary/technical.md)

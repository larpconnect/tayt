## Context

**Tayt** currently operates a nine-module Gradle `9.9.4` and Java 25 LTS build (`:parent`, `:bom`, `:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:integration`) serving `GET /healthz` through an HAProxy `3.4` **Front Door Proxy** (`haproxy`) backed by Spring Boot `4.2.1` (`server` with pre-launch Flyway `:migration`) and PostgreSQL `19.0` + PostGIS `3.7` (`database`). While the backend, database role isolation, and reverse-proxy layers are verified end-to-end, there is no web frontend module or static web container—leaving the **Walking Skeleton** one tier short of full **Steel Wire** feature delivery. Furthermore, `docker/haproxy/haproxy.cfg` currently sets `default_backend tayt_backend` and globally translates `502`/`503`/`504` (or `nbsrv(tayt_backend) eq 0`) into HTTP `500` `{"status":"DOWN"}` JSON for *every* path, which would prevent a browser from loading the web UI whenever `:server` is degraded or offline.

Prior in-force repository ADRs reviewed before authoring this design:
- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`): Centralizes shared build metadata and Spotless `kotlinGradle` formatting in `tayt-common`, while scoping Java-only linters and JaCoCo inside `plugins.withType<JavaPlugin> { ... }` across `tayt-library`, `tayt-application`, and `tayt-platform`. Notably, `ADR-0001` declares a revisit trigger for *"When a new distinct module archetype (such as a frontend or test-fixtures module) requires its own Convention Plugin."* Because `tayt-common` already isolates `JavaPlugin` reactively, `ADR-0001` remains in force without supersession while a new durable ADR records the `tayt-frontend` **Convention Plugin** archetype.
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`): Requires all Gradle plugin, Spotless formatter, and JVM coordinates to resolve from `gradle/libs.versions.toml` (**Version Catalog**), with `:parent` and `:bom` **Java Platforms** governing JVM modules.
- `adr/0003-explicit-spring-module-configuration.md` (`accepted`): Keeps `:server` as the sole Spring **Module Composition Root**; `:frontend` introduces zero JVM or Spring classes.
- `adr/0004-spec-first-openapi-with-dual-drift-guards.md` (`accepted`): Establishes `api/src/main/resources/openapi/openapi.json` as the canonical closed-schema OpenAPI `3.1` contract; `:frontend` extends this contract to TypeScript via build-time schema generation and drift verification.
- `adr/0005-standalone-spring-free-flyway-migration-cli.md` (`accepted`) and `adr/0006-three-tier-postgresql-role-and-schema-isolation.md` (`accepted`): Govern pre-launch `:migration` execution, DDL credential scrubbing, and three-tier PostgreSQL role/pool isolation; both remain unchanged and in force.

### C4 Architecture Views (Strict C4 Notation)

#### Level 2 — C4 Container Diagram (`Tayt` End-to-End Walking Skeleton with Static Web Tier and Headless Browser Verification)

```mermaid
flowchart TB
  participantActor["Participant or Organizer
[Person]
Loads the Skein web App in a desktop or mobile browser"]

  cucumberRunner["Cucumber + Testcontainers Runner (:integration)
[External Test System: JUnit 6 / Cucumber 8.1 / Testcontainers 2.0]
Provisions 4 Ephemeral Credentials, boots Compose stack, and drives HTTP & Chromium checks"]

  chromiumBrowser["Headless Chromium Browser
[External Test Container: selenium/standalone-chromium]
Loads http://haproxy:8080/ over Compose network and executes compiled SolidJS bundle"]

  subgraph taytSystem["Tayt [Software System]"]
    haproxy["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]
Single published ingress on :8080; denies /actuator/* (403), routes /healthz & /api/* to server with 500 DOWN JSON fallback, and routes default web paths to frontend"]

    frontendStatic["Static Web Tier (frontend)
[Container: Caddy 2.11 Alpine, non-root & read-only]
Serves compiled SolidJS + TailwindCSS v4 bundle, /manifest.webmanifest, and /.well-known/security.txt on :8080 (404 on unknown paths) plus internal probe on :8081"]

    serverContainer["Tayt Application Container (server)
[Container: Java 25 LTS Runtime Image]
Entrypoint runs :migration as tayt, scrubs TAYT_DATABASE_MIGRATION_*, and execs Spring Boot 4.2.1 :server on :8080 (API) and :8081 (Actuator probes)"]

    database["Primary Spatial Relational Database (database)
[Container: PostgreSQL 19.0 + PostGIS 3.7]
Hosts tayt, tayt_admin, tayt_user, and public schemas with least-privilege NOSUPERUSER roles"]
  end

  participantActor -->|"Loads web App & polls service health [HTTP/1.1 GET /, GET /healthz]"| haproxy
  cucumberRunner -->|"Executes WebDriver navigation & DOM assertions [W3C WebDriver / HTTP]"| chromiumBrowser
  cucumberRunner -->|"Verifies HTTP contracts, manifest, security.txt, 404s, and outage transitions [HTTP/1.1]"| haproxy
  chromiumBrowser -->|"Fetches HTML/JS/CSS shell and calls fetch('/healthz') [HTTP/1.1 :8080]"| haproxy
  haproxy -->|"Forwards /, /assets/*, /manifest.webmanifest, /.well-known/security.txt [HTTP/1.1 :8080]"| frontendStatic
  haproxy -->|"Probes Caddy container health [HTTP/1.1 :8081 GET /healthz]"| frontendStatic
  haproxy -->|"Forwards /healthz, /api, /api/* [HTTP/1.1 :8080, JSON]"| serverContainer
  haproxy -->|"Probes JVM process liveness [HTTP/1.1 :8081 GET /actuator/health/liveness]"| serverContainer
  serverContainer -->|"Pre-launch Flyway DDL (tayt) & runtime dual-pool queries (tayt_user, tayt_admin) [JDBC :5432]"| database
```

#### Level 3 — C4 Component Diagram (`:frontend` Bundle and Caddy `Static Web Tier` Internals)

```mermaid
flowchart TB
  haproxyIngress["Front Door Proxy (haproxy)
[Container: HAProxy 3.4 LTS]"]

  openapiSpec["Canonical OpenAPI 3.1 Contract (:api)
[Build-Time Artifact: api/src/main/resources/openapi/openapi.json]"]

  subgraph frontendContainer["Static Web Tier (frontend) [Container: Caddy 2.11 Alpine]"]
    caddyWebListener["Caddy Static File Listener (:8080)
[Component: Caddy HTTP Server]
Serves /srv/tayt/www with manifest/security.txt MIME headers, compression, nosniff, and strict 404 file_server"]

    caddyProbeListener["Caddy Internal Probe Listener (:8081)
[Component: Caddy Management Responder]
Returns HTTP 200 OK on internal GET /healthz without colliding with backend /healthz"]

    subgraph compiledBundle["Compiled SolidJS Web Bundle (/srv/tayt/www)"]
      appShell["App Shell & Landmarks (App.tsx)
[Component: SolidJS 2.0 + TailwindCSS 4.3 Root View]
Renders accessible Skein header, main landmark, and live health card"]

      healthCard["HealthStatusCard (HealthStatusCard.tsx)
[Component: SolidJS Reactive Status Region]
Displays loading, UP, and DOWN states inside aria-live=polite status region"]

      healthClient["Health API Client (healthClient.ts)
[Component: Typed Fetch Adapter]
Calls GET /healthz and maps 200 UP, 500 DOWN, and network/parse errors to deterministic UI state"]

      generatedTypes["Generated OpenAPI Schema Types (openapi-schema.d.ts)
[Component: openapi-typescript Definitions]
Compile-time contract types locked to openapi.json via verifyOpenApiTypes"]

      staticMetadata["PWA Manifest & Security Disclosure
[Component: Static Public Assets]
/manifest.webmanifest (application/manifest+json) and /.well-known/security.txt (RFC 9116)"]
    end
  end

  openapiSpec -.->|"Generates & drift-checks at build time"| generatedTypes
  haproxyIngress -->|"Routes non-API web requests [:8080]"| caddyWebListener
  haproxyIngress -->|"Checks static container liveness [:8081 GET /healthz]"| caddyProbeListener
  caddyWebListener -->|"Delivers index.html & hashed ES modules"| appShell
  caddyWebListener -->|"Delivers metadata files & 404s"| staticMetadata
  appShell -->|"Renders"| healthCard
  healthCard -->|"Reads async state from"| healthClient
  healthClient -.->|"Type-checked against"| generatedTypes
  healthClient -->|"Browser runtime fetch('/healthz') via Front Door Proxy"| haproxyIngress
```

**Diagram Boundaries, Responsibilities, Assumptions, and Open Questions:**
- **Four-container internal network with single ingress**: `haproxy` remains the sole container publishing a host port (`:8080`). `frontend`, `server`, and `database` communicate exclusively over `tayt-internal` with `expose`-only internal ports.
- **Independent static failure domain**: Splitting `haproxy` into `tayt_backend` (`/healthz`, `/api`, `/api/*`) and `tayt_static` (default web routes) guarantees that stopping or draining `server` leaves the SolidJS shell loadable at `/` while `GET /healthz` returns HAProxy's OpenAPI-valid HTTP `500` `{"status":"DOWN"}` JSON, allowing the UI to render `DOWN` cleanly.
- **Build-time contract coupling without JVM coupling**: `:frontend` reads `api/src/main/resources/openapi/openapi.json` strictly as a declared Gradle file input to verify `openapi-schema.d.ts`, keeping `:frontend` completely outside `:bom` and Java compilation graphs.
- **Assumptions**: Future client-side SPA routes and SSR public routes (`DESIGN.md`) will either occupy explicit prefixes or explicit Caddy route matchers; until client-side routing lands, Caddy serves exact static files (`/` -> `index.html`) and returns `404` for unknown paths such as `/nonexistent`.
- **Open architectural questions**: Resolved during exploration; `ADR-0001`'s new-archetype revisit trigger is addressed by adding `ADR-0007` (`tayt-frontend` **Convention Plugin**) alongside `ADR-0008` (Caddy **Static Web Tier** and HAProxy split routing) without superseding `ADR-0001`.

## Goals / Non-Goals

**Goals:**
- Establish `:frontend` (`frontend/`) as the tenth Gradle module under a dedicated `tayt-frontend` **Convention Plugin** that auto-provisions Node.js 26 LTS (`26.15.1`), runs Spotless Biome formatting, verifies OpenAPI TypeScript schema parity, runs strict TypeScript + Biome lint checks, enforces Vitest `85%` line / `90%` branch coverage, and builds the Vite production bundle within `./gradlew check build`.
- Deliver the initial **Skein** SolidJS + TypeScript + TailwindCSS v4 web **App** shell displaying live `GET /healthz` results (`UP`, `DOWN`, loading, and network-error fallback), basic PWA `manifest.webmanifest` scaffolding, and RFC 9116 `/.well-known/security.txt`.
- Package the compiled bundle into a small, read-only, unprivileged Caddy `2.11` **Static Web Tier** container (`docker/frontend/`) fronted by HAProxy split routing.
- Verify the complete browser-to-database **Steel Wire** inside `:integration` Cucumber using both HTTP edge probes and a Testcontainers headless Chromium browser container.
- Reconcile legacy `web` and `web-static` references to `frontend` across `README.md`, `DESIGN.md`, and `glossary/technical.md`.

**Non-Goals:**
- Service-worker registration or offline PWA asset caching (intentionally deferred until domain views stabilize so aggressive caching cannot mask regressions).
- Client-side multi-page routing (`@solidjs/router`) or catch-all SPA `index.html` rewrites (preserving strict HTTP `404` responses on unmapped paths).
- Server-side rendered JTE pages, authentication flows, or backend `openapi.json` endpoint additions (`GET /healthz` remains the sole public API operation).

## Decisions

### Decision 1: Govern `:frontend` via a `tayt-frontend` Convention Plugin with Auto-Provisioned Node 26 LTS, Spotless Biome, and Vitest 85%/90% Gates

- **Choice**: Add `com.github.node-gradle:gradle-node-plugin:7.1.0` (`node = "26.15.1"`, `download = true`) and `biome = "2.6.12"` to `gradle/libs.versions.toml`, and create `build-logic/src/main/kotlin/tayt-frontend.gradle.kts` applying `tayt-common` and `com.github.node-gradle.node`. Configure Spotless Biome formatting against `frontend/biome.json`, wire `npmInstall` (`npm ci`), `verifyOpenApiTypes`, `frontendTypecheck` (`tsc --noEmit`), `frontendLint` (`biome lint`), and `frontendTest` (`vitest run --coverage` enforcing `85%` line / `90%` branch thresholds) into `check`, and wire `frontendBuild` (`vite build` outputting `frontend/build/dist`) into `assemble` / `build`.
- **Rationale**: Reusing `tayt-common` gives `:frontend` shared group metadata and `*.gradle.kts` formatting without triggering `plugins.withType<JavaPlugin>` tasks. Auto-provisioning Node 26 LTS through Gradle mirrors Foojay's JDK 25 toolchain provisioning (`ADR-0001`), ensuring `./gradlew spotlessApply` and `./gradlew check build` succeed identically on clean developer machines and `.github/workflows/ci.yml` without adding a separate GitHub Actions Node setup step. Sharing `frontend/biome.json` between Spotless (`spotlessApply` / `spotlessCheck`) and `biome lint` guarantees zero formatter/linter disagreement across `.ts`, `.tsx`, `.css`, `.json`, and `.webmanifest` files.
- **Alternatives considered**:
  - *Manual system Node + root shell scripts outside Gradle*: Rejected because `./gradlew check build` and `./gradlew spotlessApply` would no longer serve as the single repository verification entry point, and CI would require duplicate toolchain configuration.
  - *Prettier + ESLint instead of Biome*: Rejected because Spotless `8.12.0` supports Biome natively as a single fast binary without Node daemon overhead during `spotlessCheck`, and Biome unifies formatting and linting with fewer transitive npm dependencies.
  - *Adding `:frontend` to `:bom` (`Java Platform`)*: Rejected because `:bom` constrains Maven/JVM module coordinates, whereas `:frontend` produces a static web bundle rather than a JAR and pins its npm dependency tree via `frontend/package-lock.json`.

### Decision 2: Latest Stable SolidJS 2.0 + Vite 8 + TailwindCSS v4 Stack with Committed, Drift-Checked `openapi-typescript` Definitions

- **Choice**: Build `frontend/` on the current stable versions (`solid-js@2.0.6`, `@solidjs/web@2.0.6`, `@solidjs/vite-plugin@3.0.1`, `vite@8.4.6`, `tailwindcss@4.3.5`, `@tailwindcss/vite@4.3.5`, `typescript@5.9.3`—pinned to the latest `5.x` release because `openapi-typescript@7.13.0` requires TypeScript `^5.x` compiler APIs, `vitest@5.1.2`, `@vitest/coverage-v8@5.1.2`, `jsdom@31.3.0`, `@testing-library/dom@10.4.2`, `@biomejs/biome@2.6.12`, and `openapi-typescript@7.13.0`). Commit generated OpenAPI schema types at `frontend/src/api/openapi-schema.d.ts` (derived from `../api/src/main/resources/openapi/openapi.json`) and verify byte-for-byte parity during `verifyOpenApiTypes` in `./gradlew :frontend:check`.
- **Rationale**: Using `@solidjs/web` + stable `@testing-library/dom` directly in Vitest avoids relying on pre-release `1.0.0-rc` wrapper packages while keeping every framework and build dependency on its latest stable major release (`AGENTS.md`). Committing `openapi-schema.d.ts` and enforcing a deterministic drift check task keeps IDE typechecking immediate on fresh clones while guaranteeing that any edit to `openapi.json` or `openapi-schema.d.ts` fails `./gradlew check` if out of sync—mirroring `ADR-0004`'s drift-guard philosophy on the client side.
- **Alternatives considered**:
  - *Hand-written TypeScript `/healthz` interfaces without OpenAPI codegen*: Rejected because client payload assumptions could silently diverge from `openapi.json` as endpoints grow.
  - *SolidJS 1.9 (`v1-latest`) + `vite-plugin-solid` 2.x*: Rejected in favor of current stable SolidJS `2.0.6` and `@solidjs/vite-plugin@3.0.1` to align with the repository's latest-stable dependency rule.
  - *Registering a service worker now (`vite-plugin-pwa`)*: Rejected for this slice because caching `/` and `/healthz` responses before offline sync rules exist risks serving stale bundles during early iterative development; shipping `/manifest.webmanifest`, icons, and meta tags establishes installable PWA metadata cleanly without cache invalidation hazards.

### Decision 3: Unprivileged Read-Only Caddy `Static Web Tier` (`docker/frontend/`) and Scoped HAProxy Backend Fallback

- **Choice**:
  1. Package `frontend` via a two-stage `docker/frontend/Dockerfile`: a `node:26.15.1-trixie-slim` build stage (honoring `ARG EXTRA_CA_CERT_PEM=""` and running `npm ci` + OpenAPI type verification + `npm run typecheck` + `npm run build`) copying static output into a `caddy:2.11.9-alpine` runtime stage running as fixed numeric non-root `10001:10001` (`tayt:tayt`) with `admin off`, `auto_https off`, `persist_config off`, `XDG_DATA_HOME=/tmp/caddy/data`, and `XDG_CONFIG_HOME=/tmp/caddy/config`. Configure `compose.yaml` with `read_only: true`, `cap_drop: [ALL]`, `security_opt: [no-new-privileges:true]`, and hardened `tmpfs: ["/tmp:rw,noexec,nosuid,nodev,size=16m,mode=1777"]`, exposing `:8080` (static files under `/srv/tayt/www` with strict `file_server` returning `404` on missing files, security and `Cache-Control` headers, `application/manifest+json` on `/manifest.webmanifest`, and `text/plain; charset=utf-8` on `/.well-known/security.txt`) and `:8081` (`GET /healthz` -> `200 OK` internal container probe).
  2. Update `docker/haproxy/haproxy.cfg` to keep `/actuator` and `/actuator/*` edge denial (`403`) first, match backend routes via separate ACLs (`acl is_healthz path /healthz`, `acl is_api_root path /api`, and `acl is_api_subpath path_beg /api/`), scope `http-request return status 500 content-type "application/json" string '{"status":"DOWN"}'` (when `nbsrv(tayt_backend) eq 0`) and `tayt_backend`'s `http-error status 502/503/504` + `http-after-response set-status 500` strictly to those backend routes / `tayt_backend`, and set `default_backend tayt_static` (`frontend:8080`, checked on `port 8081` `GET /healthz`).
- **Rationale**: Caddy `2.11` provides a small (~15 MB Alpine base), memory-safe static file server matching `DESIGN.md` and `glossary/technical.md`'s **Static Web Tier** contract without keeping Node or a JVM in the static asset path. Separating Caddy's internal probe onto `:8081` mirrors `:server`'s `:8080`/`:8081` port convention (`ADR-0004` / `healthcheck-api`) and avoids shadowing `/healthz`. Scoping HAProxy's JSON `500` synthesis exclusively to `tayt_backend` preserves every existing `/healthz` OpenAPI fallback guarantee (`healthcheck.feature`) while letting browsers load `/` from `frontend` even when `server` is completely stopped.
- **Alternatives considered**:
  - *Serving static assets directly from Spring Boot `:server`*: Rejected because it couples static asset delivery and availability to the JVM lifecycle (preventing the UI from loading and displaying degraded status when `:server` is down) and contradicts `DESIGN.md`.
  - *Catch-all SPA rewrite (`try_files {path} /index.html`)*: Rejected because it turns unknown URLs (`GET /nonexistent`) into HTTP `200` HTML responses, breaking existing `404` edge semantics before client routing namespaces are defined.
  - *Nginx `unprivileged` image*: Considered viable, but Caddy is explicitly specified in `DESIGN.md`, validates configuration cleanly via `caddy validate`, and requires minimal configuration without temp-path pid/cache workarounds beyond `XDG_*`.

### Decision 4: End-to-End Browser Verification in `:integration` via Testcontainers Headless Chromium Attached to the Compose Network

- **Choice**: Add BOM-managed `org.testcontainers:testcontainers-selenium` (governed by `testcontainers-bom:2.0.5` in `:parent`) and `org.seleniumhq.selenium:selenium-java` (governed by `spring-boot-dependencies:4.2.1`'s `selenium-bom` in `:parent`) to `gradle/libs.versions.toml` and `integration/build.gradle.kts`. Implement a dedicated `ComposeBrowserSupport` helper (keeping `ServingStackFixture.java` below Checkstyle's `500`-SLOC limit) that attaches a headless `BrowserWebDriverContainer` (`selenium/standalone-chromium:156.0-chromedriver-156.0-grid-4.55.0-20261212`) to the active Compose `tayt-internal` Docker network, navigates `RemoteWebDriver` to `http://haproxy:8080/`, and asserts via explicit WebDriver waits that the SolidJS DOM renders `"UP"` when healthy and `"DOWN"` when `server` is degraded or stopped. Extend `ArchitectureIntegrationTest` to forbid `org.openqa.selenium..` outside `:integration` alongside `org.testcontainers..`.
- **Rationale**: Attaching the headless Chromium container directly to the Compose bridge network allows it to reach `http://haproxy:8080/` natively across Linux CI (`ubuntu-latest`), rootless Docker, and macOS/Windows Docker Desktop without host-port SSH tunneling (`Testcontainers.exposeHostPorts`) or host OS browser dependencies. Sharing a single browser container across browser-tagged scenarios keeps `:integration` execution fast while proving real bundle loading, JavaScript execution, CORS/same-origin `/healthz` fetching, and reactive DOM updates end-to-end.
- **Alternatives considered**:
  - *Playwright for Java on the host JVM*: Rejected because Playwright downloads browser binaries and requires host Linux shared libraries (`libnss3`, `libatk`, etc.) outside Docker, breaking hermeticity on minimal hosts.
  - *HTTP-only verification in `:integration` without a real browser*: Rejected because static HTTP `200` checks on `index.html` cannot verify that the compiled Vite bundle boots in Chromium, executes `fetch('/healthz')` through HAProxy, and updates the rendered DOM under `200 UP` and `500 DOWN` states.

## Risks / Trade-offs

- **[Risk] First-run Node 26 LTS and npm/Chromium download latency in CI and Docker builds** -> Mitigation: Pin exact versions (`node = "26.15.1"`, `package-lock.json`, and explicit `selenium/standalone-chromium` image tag), rely on `gradle/actions/setup-gradle@v6` caching in CI, layer `package.json` + `package-lock.json` `npm ci` before source `COPY` in `docker/frontend/Dockerfile`, and reuse a single shared Chromium container across Cucumber browser scenarios in `ComposeBrowserSupport`.
- **[Risk] Gradle `:integration:test` cache staleness when `frontend/` sources change** -> Mitigation: Register `rootDir.dir("frontend")` (excluding `frontend/node_modules` and `frontend/build`) alongside `compose.yaml`, `.dockerignore`, and `docker/` as declared task inputs on `:integration:test` in `integration/build.gradle.kts`.
- **[Risk] Checkstyle 500-SLOC limit in `ServingStackFixture.java` (currently 479 lines)** -> Mitigation: Isolate Chromium container lifecycle and WebDriver queries in a new `ComposeBrowserSupport.java` helper and place frontend/browser step definitions in `FrontendStepDefinitions.java` rather than expanding `ServingStackFixture.java` or `HealthcheckStepDefinitions.java`.
- **[Risk] `security.txt` `Expires:` timestamp aging over time** -> Mitigation: Set a clear 1-year ISO-8601 expiration timestamp (`2027-12-31T23:59:59.000Z`) and assert presence of valid RFC 9116 `Contact:` and future `Expires:` fields in unit and Cucumber tests so expiration cannot pass unnoticed.
- **[Risk] Spotless Biome vs. npm Biome version skew** -> Mitigation: Pin `2.6.12` in both `gradle/libs.versions.toml` (`biome`) and `frontend/package.json` (`@biomejs/biome`) pointing at the single `frontend/biome.json` file.

## Migration Plan

1. Add `gradle-node-plugin`, `node`, `biome`, `testcontainers-selenium`, and `selenium-java` entries to `gradle/libs.versions.toml`, create `tayt-frontend.gradle.kts` in `build-logic`, and register `:frontend` in `settings.gradle.kts`.
2. Scaffold `frontend/` with SolidJS 2.0, Vite 8, TailwindCSS v4, Biome, `openapi-typescript` schema generation from `api/src/main/resources/openapi/openapi.json`, semantic `/healthz` status UI, `/manifest.webmanifest`, `/.well-known/security.txt`, and Vitest unit tests (`>= 85%` line / `>= 90%` branch coverage).
3. Add `docker/frontend/Dockerfile` and `docker/frontend/Caddyfile`, update `.dockerignore`, add the read-only unprivileged `frontend` service to `compose.yaml`, and update `docker/haproxy/haproxy.cfg` to split `/healthz` + `/api/*` (`tayt_backend`) from default web routes (`tayt_static`).
4. Update `integration/build.gradle.kts`, ArchUnit (`org.openqa.selenium..` containment), `ComposeBrowserSupport`, `FrontendStepDefinitions`, `frontend.feature`, and `healthcheck.feature` (four-service host-port isolation), plus `README.md`, `DESIGN.md`, and `glossary/technical.md`.
5. **Rollback**: Because no database schema or public `openapi.json` contract changes are made, rolling back reverts `compose.yaml` and `haproxy.cfg` to the three-service backend-only topology and removes `:frontend` from `settings.gradle.kts`.

## Open Questions

- None remaining on technical behavior. In the `adr` phase immediately following this design, two new repository-level ADRs will be drafted for confirmation (`ADR-0007` for the `tayt-frontend` **Convention Plugin**, OpenAPI TypeScript drift guard, and Biome/Vitest quality gates addressing `ADR-0001`'s new-archetype revisit trigger without superseding `ADR-0001`; and `ADR-0008` for the Caddy **Static Web Tier** and HAProxy **Front Door Proxy** split-routing architecture).

---
status: "accepted"
date: 2026-12-24
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/technical.md), ADR-0003, ADR-0004, and bootstrap-frontend-infrastructure change
informed: All Tayt contributors and agents
---

# ADR-0008: Serve the Frontend Bundle from an Unprivileged Read-Only Caddy Static Web Tier Behind Scoped HAProxy Split Routing, Verified via Testcontainers Chromium

## Context and Problem Statement

Prior to introducing `:frontend`, **Tayt**'s HAProxy **Front Door Proxy** routed all non-`/actuator` paths directly to `:server` and synthesized an HTTP `500` `{"status":"DOWN"}` JSON fallback across *every* request path whenever `:server` was unreachable. Once **Tayt** serves a browser-facing SolidJS web **App**, routing static web assets through `:server` or applying a global JSON `500` fallback across all paths would prevent users from loading the web shell during backend restarts or maintenance—defeating the UI's ability to render degraded service states and paving the way poorly for future offline-capable Progressive Web App workflows. At the same time, HTTP-only tests cannot verify that the compiled client bundle actually boots in a real browser, fetches `/healthz` through HAProxy, and updates the rendered DOM across healthy and degraded backend transitions.

How should **Tayt** host static frontend assets, partition edge routing and error fallbacks in the **Front Door Proxy**, and verify end-to-end browser behavior in `:integration`?

## Decision Drivers

- Isolate static asset serving from the `:server` JVM so the web shell, `/manifest.webmanifest`, and `/.well-known/security.txt` remain fast, cacheable, and available even when `:server` is degraded or stopped.
- Run the **Static Web Tier** with least-privilege container hardening (non-root user, read-only root filesystem, internal-only Docker network ports, dedicated internal health probe port `:8081`, and strict `404` responses on unmapped static paths).
- Preserve all existing OpenAPI `3.1` `/healthz` (`ADR-0004`) and `/actuator/*` `403` edge-denial guarantees in HAProxy while scoping proxy-level HTTP `500` `{"status":"DOWN"}` JSON fallback strictly to backend routes (`/healthz`, `/api`, `/api/*`).
- Verify the full browser-to-database **Steel Wire** inside `./gradlew :integration:check` without requiring non-containerized browser binaries or OS-specific shared libraries on developer or CI hosts.

## Considered Options

- Dedicated read-only, unprivileged Caddy `2.11` **Static Web Tier** container (`frontend`, serving static files on `:8080` with strict `404` resolution and an internal probe on `:8081`) fronted by HAProxy split routing (`/actuator/*` -> `403`; `/healthz`, `/api`, `/api/*` -> `server:8080` with `500` `{"status":"DOWN"}` JSON fallback; all other paths -> `frontend:8080`), verified end-to-end in `:integration` Cucumber using a Testcontainers headless Chromium container attached to the Compose network.
- Serve compiled frontend static files directly from Spring Boot `:server` (`classpath:/static/`) behind the existing single-backend HAProxy configuration.
- Caddy **Static Web Tier** with a catch-all SPA rewrite (`try_files {path} /index.html`) returning HTTP `200` `index.html` for all non-API paths.
- Verify frontend integration via host-installed Playwright browser binaries or HTTP-only asset probes without Testcontainers Chromium.

## Decision Outcome

Chosen option: "Dedicated read-only, unprivileged Caddy `2.11` **Static Web Tier** container (`frontend`, serving static files on `:8080` with strict `404` resolution and an internal probe on `:8081`) fronted by HAProxy split routing (`/actuator/*` -> `403`; `/healthz`, `/api`, `/api/*` -> `server:8080` with `500` `{"status":"DOWN"}` JSON fallback; all other paths -> `frontend:8080`), verified end-to-end in `:integration` Cucumber using a Testcontainers headless Chromium container attached to the Compose network", because it decouples static web availability from JVM restarts, preserves exact HTTP `404` and OpenAPI `500` JSON contracts per route class, hardens the static container runtime, and proves real browser DOM rendering hermetically inside Docker.

- `docker/frontend/Dockerfile` compiles `:frontend` in a Node 26 LTS build stage and copies only the static bundle (`/srv/tayt/www`) and `docker/frontend/Caddyfile` into a `caddy:2.11.9-alpine` runtime stage executing as unprivileged `tayt:tayt`, configured in `compose.yaml` with `read_only: true`, `tmpfs: ["/tmp"]`, and internal-only ports `8080` (web assets) and `8081` (`GET /healthz` -> `200` internal probe).
- Caddy disables the admin API, automatic HTTPS (terminated/managed at the edge), and config persistence, sets explicit `application/manifest+json` and `text/plain; charset=utf-8` headers for `/manifest.webmanifest` and `/.well-known/security.txt`, and uses `file_server` without catch-all `index.html` rewrites so unknown paths (such as `GET /nonexistent`) return HTTP `404`.
- `docker/haproxy/haproxy.cfg` evaluates `/actuator` and `/actuator/*` `403` denial first, routes `/healthz`, `/api`, and `/api/*` to `tayt_backend` (`server:8080`, probed on `:8081/actuator/health/liveness`) with HTTP `500` `application/json` `{"status":"DOWN"}` synthesis on backend unavailability, and routes all remaining traffic to `tayt_static` (`frontend:8080`, probed on `:8081/healthz`).
- `:integration` attaches a Testcontainers headless Chromium container (`org.testcontainers:testcontainers-selenium` + Selenium `RemoteWebDriver`) to the Compose internal network, loading `http://haproxy:8080/` in Cucumber scenarios to assert live DOM rendering of `"UP"` and `"DOWN"` across healthy, degraded, and stopped-`server` states, while ArchUnit forbids `org.openqa.selenium..` outside `:integration` alongside `org.testcontainers..`.

### Consequences

- Good, because users can load the **Skein** web shell even while `:server` is down or restarting, and the UI accurately displays `"DOWN"` by consuming HAProxy's backend-scoped `500` `{"status":"DOWN"}` response on `/healthz`.
- Good, because the Caddy container holds zero secrets, zero database connectivity, a read-only root filesystem, and an unprivileged UID/GID, minimizing edge attack surface.
- Good, because Testcontainers Chromium runs entirely inside Docker over the Compose bridge network, requiring zero host browser packages on developer laptops or CI runners.
- Bad, because `compose.yaml` and `:integration` now build and run four services (`haproxy`, `frontend`, `server`, `database`) plus a headless Chromium test container during `./gradlew :integration:check`.
- Bad, because when client-side multi-page routes (e.g., `/studios/*` or `/app/*`) are added in future slices, explicit route prefixes or Caddy/HAProxy matchers must be declared rather than relying on an indiscriminate `/* -> /index.html` rewrite.

### Confirmation

- Cucumber scenarios in `:integration` verify that only `haproxy` publishes a host port (`frontend`, `server`, and `database` publish none), that `/`, `/manifest.webmanifest`, and `/.well-known/security.txt` return HTTP `200` even when `server` is stopped, that `GET /nonexistent` returns HTTP `404`, and that `GET /healthz` continues to return OpenAPI-valid HTTP `500` `{"status":"DOWN"}` JSON when `server` is degraded or stopped.
- Cucumber headless Chromium scenarios in `:integration` load `http://haproxy:8080/` and verify rendered DOM `"UP"` and `"DOWN"` states end-to-end.
- ArchUnit in `:integration` verifies zero `org.testcontainers..` and `org.openqa.selenium..` dependencies outside `:integration`.

## Pros and Cons of the Options

### Unprivileged read-only Caddy **Static Web Tier** + scoped HAProxy split routing + Testcontainers Chromium E2E

Separate static asset serving into Caddy on `:8080`/`:8081`, scope HAProxy JSON `500` fallbacks to `/healthz` and `/api/*`, and test rendered UI states via Testcontainers Chromium.

- Good, because it matches the target **Static Web Tier** architecture in `DESIGN.md` and `glossary/technical.md` from the very first frontend slice.
- Good, because failure domains, MIME headers, `404` behavior, and real browser JS/DOM execution are all tested end-to-end.
- Neutral, because both `:server` and `frontend` follow the same `:8080` traffic / `:8081` internal probe port convention inside `tayt-internal`.
- Bad, because pulling and starting `selenium/standalone-chromium` adds modest container startup overhead to `:integration:check`.

### Serve static assets directly from Spring Boot `:server`

Bundle compiled frontend files into `:server` static resources with a single HAProxy backend.

- Good, because `compose.yaml` keeps three containers instead of four.
- Bad, because any `:server` outage or restart takes down the entire web shell and forces static asset I/O through the JVM.

### Caddy with catch-all `try_files {path} /index.html` SPA rewrite

Rewrite every unknown non-API path to `/index.html` with HTTP `200`.

- Good, because arbitrary future client-side URLs resolve to `index.html` automatically.
- Bad, because mistyped asset/page URLs (`GET /nonexistent`) silently return HTTP `200` HTML instead of `404`, violating existing edge contract expectations and conflicting with future mixed SSR (`JTE`) + SPA URL routing (`DESIGN.md`).

### Host Playwright binaries or HTTP-only `:integration` tests

Run browser tests using host-downloaded Playwright binaries or omit browser execution in `:integration`.

- Good, because HTTP-only tests avoid starting a Chromium container, and Playwright offers ergonomic selectors.
- Bad, because host Playwright binaries depend on host OS shared libraries outside Docker, while HTTP-only probes fail to test actual browser bundle execution and reactive DOM rendering.

## More Information

- Related ADRs: `adr/0003-explicit-spring-module-configuration.md`, `adr/0004-spec-first-openapi-with-dual-drift-guards.md`, `adr/0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md`
- Related change: `openspec/changes/bootstrap-frontend-infrastructure/design.md`
- Related specs: `openspec/changes/bootstrap-frontend-infrastructure/specs/frontend-application/spec.md`, `openspec/changes/bootstrap-frontend-infrastructure/specs/serving-infrastructure/spec.md`
- Revisit trigger: When client-side SPA routing (`@solidjs/router`) and server-side JTE public pages (`DESIGN.md`) introduce shared URL path namespaces requiring explicit HAProxy/Caddy route table partitioning, or when an external CDN fronts static assets in multi-node production deployments.

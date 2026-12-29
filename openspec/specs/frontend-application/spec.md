# frontend-application Specification

## Purpose
Defines the `:frontend` web application shell, OpenAPI-synchronized `/healthz` client, PWA manifest scaffolding, RFC 9116 security disclosure, and unprivileged read-only Caddy **Static Web Tier** container for **Tayt** (**Skein**).

## Requirements

### Requirement: OpenAPI-synchronized web application shell and live health display
The `:frontend` module (`frontend/`) SHALL implement a TypeScript, SolidJS, Vite, and TailwindCSS v4 web **App** shell whose `/healthz` client payload types are generated from `:api`'s canonical `openapi.json`, rendering an accessible `<header>`, `<main>` landmark, and live health status view that queries `GET /healthz` and displays loading, healthy (`UP`), degraded (`DOWN`), and unreachable states.

#### Scenario: Healthy backend renders UP in the web application shell
- **GIVEN** the web **App** shell is loaded in a browser and `GET /healthz` returns HTTP `200` with JSON body `{"status": "UP"}`
- **WHEN** the application shell completes its initial health query
- **THEN** the rendered page displays the **Skein** header, a `<main>` landmark, and an accessible live status indicator reporting `"UP"`

#### Scenario: Degraded backend HTTP 500 response renders DOWN in the web application shell
- **GIVEN** the web **App** shell is loaded in a browser and `GET /healthz` returns HTTP `500` with JSON body `{"status": "DOWN"}`
- **WHEN** the application shell evaluates the `/healthz` response
- **THEN** the rendered page remains interactive and displays an accessible status indicator reporting `"DOWN"`

#### Scenario: Network error querying /healthz degrades gracefully to DOWN
- **GIVEN** the web **App** shell is loaded in a browser and `GET /healthz` fails with a network error or non-JSON gateway failure
- **WHEN** the application shell handles the failed fetch
- **THEN** the rendered page catches the failure without unhandled script errors and reports service status `"DOWN"`

#### Scenario: OpenAPI TypeScript contract drift fails frontend verification
- **GIVEN** `:frontend` generates its TypeScript API schema types from `api/src/main/resources/openapi/openapi.json`
- **WHEN** `openapi.json` and `:frontend`'s committed or expected TypeScript API contract diverge during `./gradlew :frontend:check`
- **THEN** the verification task fails with a non-zero exit status identifying the out-of-sync contract

### Requirement: Progressive Web App manifest scaffolding and RFC 9116 security disclosure
The `:frontend` bundle SHALL link and publish a Progressive Web App web manifest at `/manifest.webmanifest` (with application metadata and icon descriptors, without registering an offline caching service worker) and an RFC 9116 security disclosure file at `/.well-known/security.txt` containing `Contact:` and `Expires:` fields aligned with `SECURITY.md`.

#### Scenario: Browser retrieves linked PWA manifest metadata
- **GIVEN** the compiled `:frontend` bundle is served by the **Static Web Tier**
- **WHEN** a client requests `GET /` and follows the `<link rel="manifest" href="/manifest.webmanifest">` reference
- **THEN** `GET /manifest.webmanifest` returns HTTP `200` with `Content-Type` matching `application/manifest+json` and valid JSON containing `name`, `short_name`, `start_url`, `display`, and `icons` without registering a service worker

#### Scenario: External researcher retrieves RFC 9116 security.txt
- **GIVEN** the compiled `:frontend` bundle is served by the **Static Web Tier**
- **WHEN** a client sends `GET /.well-known/security.txt`
- **THEN** the server responds with HTTP `200`, `text/plain` media type, and RFC 9116 `Contact:` (referencing the repository GitHub Security Advisory reporting URL) and future ISO-8601 `Expires:` directives

### Requirement: Read-only unprivileged Caddy Static Web Tier container
The repository SHALL define `docker/frontend/` (`Dockerfile` and `Caddyfile`) building `:frontend`'s static production bundle and serving it from a minimal Caddy **Static Web Tier** container running as a non-root user on an unprivileged internal port (`8080`), exposing an internal container health probe on a dedicated internal management port (`8081`) and returning HTTP `404` for unmapped paths rather than rewriting unknown paths to `index.html`.

#### Scenario: Static Web Tier serves compiled assets as a non-root user
- **GIVEN** the `frontend` container image is built from `docker/frontend/Dockerfile` and started with a read-only root filesystem (plus writable ephemeral `/tmp` if required)
- **WHEN** the container process state and HTTP responses for `/` and `/assets/*` are inspected
- **THEN** Caddy runs under a non-root UID/GID and serves the compiled HTML, JavaScript, and CSS assets with HTTP `200`

#### Scenario: Unmapped static path returns HTTP 404 without SPA fallback rewrite
- **GIVEN** the `frontend` **Static Web Tier** container is running
- **WHEN** a client requests an unmapped path such as `GET /nonexistent`
- **THEN** Caddy responds with HTTP `404` rather than serving `index.html` with HTTP `200`

#### Scenario: Internal Static Web Tier health probe succeeds on internal management port
- **GIVEN** the `frontend` **Static Web Tier** container is running
- **WHEN** the **Front Door Proxy** or container healthcheck sends `GET /healthz` to Caddy's internal probe listener on port `8081`
- **THEN** Caddy responds with HTTP `200` without colliding with `:server`'s public `GET /healthz` API route

### Requirement: Distinct signed-out and signed-in web views synchronized with /api/auth/session
The `:frontend` SolidJS web **App** shell (`frontend/src/`) SHALL consume OpenAPI-generated TypeScript types for `/api/auth/*` and `/api/v1/*`, echo the `XSRF-TOKEN` SPA CSRF cookie in `X-XSRF-TOKEN` on mutating `POST` and `PATCH` requests, and render signed-out welcome, post-authentication onboarding (`onboardingCompleted: false`), and signed-in workspace (`onboardingCompleted: true`, including **Profile** and **Studios** onboarding) views under strict CSP.

#### Scenario: Unauthenticated visitor sees the signed-out welcome view with Sign in with Google link
- **GIVEN** the web **App** shell loads in a browser while `GET /healthz` returns HTTP `200` `{"status": "UP"}` and `GET /api/auth/session` returns HTTP `200` reporting `"authenticated": false` and `"googleLoginEnabled": true`
- **WHEN** the initial health and session checks settle
- **THEN** the page renders the signed-out welcome view containing an accessible "Sign in with Google" link targeting `/api/auth/login/google`, retains `<header>`, `<main>`, and `"UP"` health indicator visibility, and does not render onboarding or signed-in workspace details or a "Sign out" button

#### Scenario: Newly authenticated User sees the post-authentication onboarding view with pre-filled display name and pronoun quick-pick chips
- **GIVEN** a newly authenticated **User** loads the web **App** shell while `GET /healthz` returns HTTP `200` `{"status": "UP"}`, `GET /api/auth/session` returns HTTP `200` reporting `"authenticated": true` and `"onboardingCompleted": false` (alongside an `XSRF-TOKEN` cookie), and `GET /api/v1/pronounPresets` returns the seeded quick-pick presets
- **WHEN** the initial session and preset fetches settle and the **User** selects a quick-pick pronoun chip (or types custom pronouns), enters an optional multi-line background bio, and submits onboarding
- **THEN** the page first renders the distinct onboarding view (`data-testid="onboarding-view"`) pre-filling **Display name** from the session, rendering the quick-pick chips (`he/him`, `she/her`, `they/them`, `she/they`, `he/they`, `xe/xem/xyr`, `ask`, `any`) plus a "Sign out" control, and upon submission echoes the `XSRF-TOKEN` cookie value in `X-XSRF-TOKEN` on `POST /api/v1/users/me:completeOnboarding` and transitions into the signed-in workspace view displaying the saved `displayName`, `pronouns`, and `background`

#### Scenario: Authenticated User sees the distinct signed-in workspace view and can sign out
- **GIVEN** an authenticated **User** loads the web **App** shell while `GET /healthz` returns HTTP `200` `{"status": "UP"}` and `GET /api/auth/session` returns HTTP `200` reporting `"authenticated": true` and `"onboardingCompleted": true` with the **User**'s `displayName`, `primaryEmail`, `instanceAdmin`, `studioRegistration`, and an `XSRF-TOKEN` cookie
- **WHEN** `GET /api/v1/users/me/profile` and `GET /api/v1/studios?mine=true` settle, the **User** optionally activates **"Edit profile"** to save changes via `PATCH /api/v1/users/me/profile`, and subsequently activates "Sign out"
- **THEN** the page renders the distinct signed-in workspace view displaying the **User**'s `displayName`, `primaryEmail`, any saved `pronouns` and `background`, **"Edit profile"**, a **Studios** section listing their owned **Studios** and active creation policy, and "Sign out" (omitting the signed-out "Sign in with Google" prompt), echoes `XSRF-TOKEN` in `X-XSRF-TOKEN` on `PATCH /api/v1/users/me/profile?updateMask=displayName,pronouns,background`, and upon activating "Sign out" echoes `XSRF-TOKEN` in `X-XSRF-TOKEN` on `POST /api/auth/logout` and transitions cleanly back to the signed-out welcome view

#### Scenario: Authorized User creates a Studio from the workspace with live non-UUID Alias preview while restricted Users see policy guidance
- **GIVEN** an onboarded **User** is viewing the signed-in workspace **Studios** section
- **WHEN** `studioRegistration.canCreateStudio` is `true`, the **User** opens **"Create studio"**, enters a **Display name** (auto-suggesting a lowercase `[a-z]` kebab-case **Alias** that can be customized and rejects leading digits, reserved tokens, and UUID shapes), optionally enters a description (and, when `user.instanceAdmin` is `true`, an optional **Owner email**), and submits
- **THEN** the client sends `POST /api/v1/studios` with `X-XSRF-TOKEN`, refreshes the **Studios** list and session quota metadata to show the newly created **Studio** (`displayName` and `alias`), whereas when `studioRegistration.canCreateStudio` is `false` the workspace hides or disables creation and displays clear guidance indicating whether creation is restricted to **Instance Admins** (`ADMIN_ONLY`) or the **User** has reached `maxOwnedStudiosPerUser`

#### Scenario: Backend outage degrades health display to DOWN without unhandled auth console errors
- **GIVEN** the web **App** shell loads in a browser while `:server` is stopped or degraded (`GET /healthz` returns HTTP `500` `{"status": "DOWN"}` or fails)
- **WHEN** the application shell handles the degraded backend state
- **THEN** the page renders service status `"DOWN"` in the health indicator without throwing unhandled JavaScript errors or unexpected severe browser console errors

## MODIFIED Requirements

### Requirement: Spec-first OpenAPI 3.1 contract for browser-for-frontend authentication endpoints
The `:api` module SHALL define closed JSON schemas (`additionalProperties: false`), `X-XSRF-TOKEN` mutation headers, optional `X-Trace-Id` **Correlation ID** headers, and `GET /api/auth/session` (including `instanceAdmin` and `studioRegistration` policy metadata across `ADMIN_ONLY`, `INVITE_ONLY`, and `SELF_SERVE`) in `openapi.json`, while `:server`'s `SecurityFilterChain` SHALL expose `/api/auth/login/google`, `/api/auth/callback/google`, and `/api/auth/logout` with split route parity.

#### Scenario: Signed-out session inspection returns unauthenticated 200 JSON
- **GIVEN** a client sends `GET /api/auth/session` without a session cookie or with an unknown, expired, or revoked session cookie
- **WHEN** `:server` evaluates the current session state through `SecurityFilterChain` and `AuthController`
- **THEN** `:server` responds with HTTP `200`, `Content-Type: application/json`, an `X-Trace-Id` header matching `^[0-9a-f]{32}$`, and an OpenAPI-valid JSON payload reporting `"authenticated": false` and whether Google sign-in is currently enabled, clearing any stale session cookie without returning HTTP `401`

#### Scenario: Signed-in session inspection returns authenticated User Profile and primary email
- **GIVEN** a **User** holds an active, unexpired session cookie matching a `token_hash` in `tayt_admin.user_sessions`
- **WHEN** the client sends `GET /api/auth/session` with that cookie
- **THEN** `SecurityFilterChain` resolves the authenticated principal (`UserId` and `PublicUserId`) via `tayt_admin.user_sessions` and `tayt_admin.user_session_factors`, `:server` loads the **User**'s external UUIDv4 `public_id`, **Profile** display name, primary email, own-user `tayt_admin.user_onboarding_completions` presence, own-user `tayt_admin.instance_admins` presence, and own-user `tayt_user.studio_admins` count from `tayt_user` under Row-Level Security, and `:server` responds with HTTP `200`, `Content-Type: application/json`, an `X-Trace-Id` header matching `^[0-9a-f]{32}$`, and an OpenAPI-valid JSON payload reporting `"authenticated": true`, the **User**'s UUIDv4 `id` (`public_id`, never exposing internal UUIDv7 `users.id`), `displayName`, `primaryEmail`, `onboardingCompleted`, `instanceAdmin`, and `studioRegistration` (`mode` in `ADMIN_ONLY` | `INVITE_ONLY` | `SELF_SERVE`, `maxOwnedStudiosPerUser`, `ownedStudioCount`, `canCreateStudio`)

#### Scenario: Authentication redirects, logouts, and ProblemDetail errors emit OpenAPI-valid X-Trace-Id headers
- **GIVEN** `:server`'s `SecurityFilterChain` processes `GET /api/auth/login/google`, `GET /api/auth/callback/google`, or `POST /api/auth/logout` resulting in a `302` redirect, `204` logout, or `400`/`401`/`403`/`409`/`500`/`503` `application/problem+json` response
- **WHEN** OpenAPI wire validation inspects the response headers and payload
- **THEN** every response conforms to `openapi.json` and carries an `X-Trace-Id` header matching `^[0-9a-f]{32}$` equal to the **Correlation ID** recorded in `:server`'s structured logs

#### Scenario: OpenAPI route-parity guard verifies all /api/auth/* endpoints
- **GIVEN** `:api` registers its Spring MVC request mappings (`GET /healthz`, `GET /api/auth/session`, and `/api/v1/*`) and `:server` wires its `SecurityFilterChain` ceremony endpoints (`GET /api/auth/login/google`, `GET /api/auth/callback/google`, and `POST /api/auth/logout`)
- **WHEN** the OpenAPI route-parity checks execute during `./gradlew :api:check` and `./gradlew :server:check`
- **THEN** `:api` verifies one-to-one parity between registered Spring MVC routes and all non-ceremony `openapi.json` routes, and `:server` verifies one-to-one parity between `(Spring MVC routes ∪ declared SecurityFilterChain ceremony routes)` (`GET /healthz`, `GET /api/auth/session`, `GET /api/auth/login/google`, `GET /api/auth/callback/google`, `POST /api/auth/logout`, `GET /api/v1/users/{user}/profile`, `PATCH /api/v1/users/{user}/profile`, `POST /api/v1/users/{user}:completeOnboarding`, `GET /api/v1/pronounPresets`, `GET /api/v1/pronounPresets/{pronounPreset}`, `POST /api/v1/studios`, `GET /api/v1/studios`, `GET /api/v1/studios/{studio}`, `POST /api/v1/studioInvites`, `GET /api/v1/studioInvites`, `POST /api/v1/studioInvites:inspect`, and `POST /api/v1/studioInvites/{studioInvite}:revoke`) and `openapi.json` with zero undocumented or overlapping routes

### Requirement: Spring Security 7 SecurityFilterChain session resolution, FactorGrantedAuthority persistence, and SPA CSRF protection
The `:server` **Module Composition Root** SHALL configure an explicit Spring Security 7 `SecurityFilterChain` (`proxyBeanMethods = false`, container `HttpSession` disabled) backed by a database `SecurityContextRepository` (`tayt_admin.user_sessions` and `tayt_admin.user_session_factors`), `http.csrf(csrf -> csrf.spa())` paired with `Origin` / `Sec-Fetch-Site` checks, security headers, and RFC 9457 `401`/`403` `ProblemDetail` handlers.

#### Scenario: Active session cookie populates SecurityContext with TaytAuthenticatedPrincipal and persisted FactorGrantedAuthority timestamps
- **GIVEN** an authenticated **User** holds an active, unexpired `tayt_session` cookie whose SHA-256 `token_hash` exists in `tayt_admin.user_sessions` alongside a `FACTOR_AUTHORIZATION_CODE` row and `issued_at` timestamp in `tayt_admin.user_session_factors`
- **WHEN** a request targeting `GET /api/auth/session` or `/api/v1/*` passes through `:server`'s `SecurityFilterChain`
- **THEN** `SecurityContextRepository` resolves the **User**'s internal UUIDv7 `UserId` and external UUIDv4 `PublicUserId` into a **Null-Marked** `TaytAuthenticatedPrincipal` without creating a Servlet `HttpSession` and restores each persisted `FactorGrantedAuthority` with its original `issued_at` timestamp on the authenticated `SecurityContext`

#### Scenario: Safe GET request issues SPA XSRF-TOKEN cookie and mutating request without valid X-XSRF-TOKEN is rejected with 403 ProblemDetail
- **GIVEN** `:server` configures Spring Security 7 `http.csrf(csrf -> csrf.spa())`
- **WHEN** a client first sends `GET /api/auth/session` and subsequently sends `POST /api/auth/logout`, `POST /api/v1/users/me:completeOnboarding`, `PATCH /api/v1/users/me/profile`, `POST /api/v1/studios`, `POST /api/v1/studioInvites`, `POST /api/v1/studioInvites:inspect`, or `POST /api/v1/studioInvites/{studioInvite}:revoke` without a matching `X-XSRF-TOKEN` header (or without the `XSRF-TOKEN` cookie)
- **THEN** `GET /api/auth/session` emits a non-`HttpOnly`, `SameSite=Lax; Path=/` `XSRF-TOKEN` cookie (`Secure` when `publicBaseUrl` uses `https://`), and the mutating request lacking a valid `X-XSRF-TOKEN` header fails closed at the filter chain with HTTP `403`, `Content-Type: application/problem+json`, an `X-Trace-Id` **Correlation ID** header matching `^[0-9a-f]{32}$`, and zero session, **Profile**, **Studio**, or invite state mutations

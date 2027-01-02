# user-authentication Specification

## Purpose
Defines the spec-first OpenAPI `3.1` `/api/auth/*` browser-for-frontend authentication endpoints, Google OIDC authorization-code + PKCE `S256` + browser-bound `tayt_oauth_state` Login CSRF protection, bounded `Caffeine` discovery and JWKS caching, RS256 ID-token verification, atomic 3NF–5NF **User** provisioning, hashed database session cookies, and explicit session logout for **Tayt** (**Skein**).

## Requirements

### Requirement: Spec-first OpenAPI 3.1 contract for browser-for-frontend authentication endpoints
The `:api` module SHALL define closed JSON schemas (`additionalProperties: false`), `X-XSRF-TOKEN` mutation headers, `X-Trace-Id` **Correlation ID** headers, and `GET /api/auth/session` (including `instanceAdmin` and four-mode `studioRegistration` policy metadata) in `openapi.json`, while `:server`'s `SecurityFilterChain` SHALL expose `/api/auth/login/google`, `/api/auth/callback/google`, and `/api/auth/logout` with split route parity.

#### Scenario: Signed-out session inspection returns unauthenticated 200 JSON
- **GIVEN** a client sends `GET /api/auth/session` without a session cookie or with an unknown, expired, or revoked session cookie
- **WHEN** `:server` evaluates the current session state through `SecurityFilterChain` and `AuthController`
- **THEN** `:server` responds with HTTP `200`, `Content-Type: application/json`, an `X-Trace-Id` header matching `^[0-9a-f]{32}$`, and an OpenAPI-valid JSON payload reporting `"authenticated": false` and whether Google sign-in is currently enabled, clearing any stale session cookie without returning HTTP `401`

#### Scenario: Signed-in session inspection returns authenticated User Profile and primary email
- **GIVEN** a **User** holds an active, unexpired session cookie matching a `token_hash` in `tayt_admin.user_sessions`
- **WHEN** the client sends `GET /api/auth/session` with that cookie
- **THEN** `SecurityFilterChain` resolves the authenticated principal (`UserId` and `PublicUserId`) via `tayt_admin.user_sessions` and `tayt_admin.user_session_factors`, `:server` loads the **User**'s external UUIDv4 `public_id`, **Profile** display name, primary email, own-user `tayt_admin.user_onboarding_completions` presence, own-user `tayt_admin.instance_admins` presence, own-user `tayt_user.studio_admins` count, and own-user `tayt_admin.studio_request_open_aliases` count from `tayt_user` under Row-Level Security, and `:server` responds with HTTP `200`, `Content-Type: application/json`, an `X-Trace-Id` header matching `^[0-9a-f]{32}$`, and an OpenAPI-valid JSON payload reporting `"authenticated": true`, the **User**'s UUIDv4 `id` (`public_id`, never exposing internal UUIDv7 `users.id`), `displayName`, `primaryEmail`, `onboardingCompleted`, `instanceAdmin`, and `studioRegistration` (`mode` in `ADMIN_ONLY` | `INVITE_ONLY` | `ADMIN_APPROVAL` | `SELF_SERVE`, `maxOwnedStudiosPerUser`, `ownedStudioCount`, `canCreateStudio`, `maxOpenRequestsPerUser`, `openRequestCount`, `canRequestStudio`)

#### Scenario: Authentication redirects, logouts, and ProblemDetail errors emit OpenAPI-valid X-Trace-Id headers
- **GIVEN** `:server`'s `SecurityFilterChain` processes `GET /api/auth/login/google`, `GET /api/auth/callback/google`, or `POST /api/auth/logout` resulting in a `302` redirect, `204` logout, or `400`/`401`/`403`/`409`/`500`/`503` `application/problem+json` response
- **WHEN** OpenAPI wire validation inspects the response headers and payload
- **THEN** every response conforms to `openapi.json` and carries an `X-Trace-Id` header matching `^[0-9a-f]{32}$` equal to the **Correlation ID** recorded in `:server`'s structured logs

#### Scenario: OpenAPI route-parity guard verifies all /api/auth/* endpoints
- **GIVEN** `:api` registers its Spring MVC request mappings (`GET /healthz`, `GET /api/auth/session`, and `/api/v1/*`) and `:server` wires its `SecurityFilterChain` ceremony endpoints (`GET /api/auth/login/google`, `GET /api/auth/callback/google`, and `POST /api/auth/logout`)
- **WHEN** the OpenAPI route-parity checks execute during `./gradlew :api:check` and `./gradlew :server:check`
- **THEN** `:api` verifies one-to-one parity between registered Spring MVC routes and all non-ceremony `openapi.json` routes, and `:server` verifies one-to-one parity between `(Spring MVC routes ∪ declared SecurityFilterChain ceremony routes)` (`GET /healthz`, `GET /api/auth/session`, `GET /api/auth/login/google`, `GET /api/auth/callback/google`, `POST /api/auth/logout`, `GET /api/v1/users/{user}/profile`, `PATCH /api/v1/users/{user}/profile`, `POST /api/v1/users/{user}:completeOnboarding`, `GET /api/v1/pronounPresets`, `GET /api/v1/pronounPresets/{pronounPreset}`, `POST /api/v1/studios`, `GET /api/v1/studios`, `GET /api/v1/studios/{studio}`, `POST /api/v1/studioInvites`, `GET /api/v1/studioInvites`, `POST /api/v1/studioInvites:inspect`, `POST /api/v1/studioInvites/{studioInvite}:revoke`, `POST /api/v1/studioRequests`, `GET /api/v1/studioRequests`, `POST /api/v1/studioRequests/{studioRequest}:cancel`, `POST /api/v1/studioRequests/{studioRequest}:approve`, and `POST /api/v1/studioRequests/{studioRequest}:reject`) and `openapi.json` with zero undocumented or overlapping routes

### Requirement: Google OIDC authorization initiation with PKCE S256, browser binding, and state/nonce persistence
When `tayt.auth.google.client-id` and `tayt.auth.google.client-secret` are configured, Spring Security's OAuth2 authorization endpoint at `GET /api/auth/login/google` SHALL persist `state_hash`, 32-byte `browser_binding_hash`, `nonce`, `pkce_code_verifier`, and `expires_at` in `tayt_admin.oauth_authorization_requests` via `AuthorizationRequestRepository`, set the `tayt_oauth_state` cookie, and redirect (`302`) with PKCE `S256`.

#### Scenario: Visitor initiates Google sign-in when credentials are configured
- **GIVEN** `:server` is running with non-blank `tayt.auth.google.client-id` and `tayt.auth.google.client-secret` (loaded from `/etc/tayt/tayt.yaml`, `/run/secrets/tayt/`, or `TAYT_AUTH_GOOGLE_*` relaxed binding) and an enabled `google` row in `tayt_admin.oauth_providers`
- **WHEN** a browser requests `GET /api/auth/login/google`
- **THEN** `:server`'s `SecurityFilterChain` records a single-use row in `tayt_admin.oauth_authorization_requests` keyed by `state_hash` with the 32-byte SHA-256 `browser_binding_hash` of the issued `tayt_oauth_state` cookie without creating an `HttpSession`, emits `Set-Cookie` for `tayt_oauth_state` (`HttpOnly; SameSite=Lax; Path=/api/auth/callback/google`), and responds with HTTP `302` whose `Location` header targets the configured OIDC authorization endpoint with `response_type=code`, `scope=openid email profile`, `client_id`, `redirect_uri` rooted at `tayt.public-base-url` and ending in `/api/auth/callback/google`, `state`, `nonce`, `code_challenge`, and `code_challenge_method=S256`

#### Scenario: Server boots without Google credentials and fails closed on sign-in initiation
- **GIVEN** `:server` starts with `tayt.auth.google.client-id` or `tayt.auth.google.client-secret` unset or blank across YAML, `configtree`, and environment sources
- **WHEN** `:server` finishes startup and a client requests `GET /healthz`, `GET /api/auth/session`, and `GET /api/auth/login/google`
- **THEN** `GET /healthz` returns HTTP `200` `{"status": "UP"}`, `GET /api/auth/session` returns HTTP `200` reporting `"authenticated": false` and `"googleLoginEnabled": false`, and `GET /api/auth/login/google` fails closed in the filter chain with HTTP `503` and an OpenAPI-valid `application/problem+json` response

#### Scenario: Configured issuer mismatch fails closed when identities or handshakes exist
- **GIVEN** `tayt_admin.oauth_providers` has an enabled `google` row whose `issuer_uri` differs from the configured `tayt.auth.google.issuer-uri` and at least one row exists in `tayt_admin.oauth_identities` or `tayt_admin.oauth_authorization_requests` referencing that `provider_id`
- **WHEN** a client requests `GET /api/auth/login/google`
- **THEN** `:server` treats `oauth_providers.issuer_uri` as immutable, refuses to update the row in place, logs an error, and fails closed with HTTP `503` `application/problem+json` without issuing an authorization redirect

### Requirement: Bounded OIDC discovery and JWKS caching with HTTPS endpoint enforcement
The `:server` OIDC adapter SHALL cache OIDC discovery metadata and `NimbusJwtDecoder` instances using bounded `Caffeine` caches and SHALL require `https://` for discovered `authorization_endpoint`, `token_endpoint`, and `jwks_uri` whenever the configured `tayt.auth.google.issuer-uri` uses `https://`.

#### Scenario: HTTPS issuer rejects non-HTTPS discovered endpoints
- **GIVEN** `tayt.auth.google.issuer-uri` uses the `https://` scheme and discovery returns an `http://` `authorization_endpoint`, `token_endpoint`, or `jwks_uri`
- **WHEN** `:server` validates the OIDC discovery metadata
- **THEN** `:server` rejects the discovery document without calling the non-HTTPS endpoint and fails closed with HTTP `503` `application/problem+json`

### Requirement: Single-use OIDC callback verification, Login CSRF defense, and atomic User provisioning
Spring Security's OAuth2 redirection endpoint at `GET /api/auth/callback/google` SHALL consume `oauth_authorization_requests` (`state_hash` + `tayt_oauth_state` `browser_binding_hash`) before outbound HTTP, verify the RS256 ID Token (`iss`, `aud`, `azp`, `exp`, `nonce`, `email_verified = true`), discard upstream tokens, resolve/provision **Users** (`409` on email collision), reconcile `tayt.admin.bootstrap-emails`, persist `user_sessions` and `FACTOR_AUTHORIZATION_CODE`, and redirect to `/`.

#### Scenario: First-time Google visitor completes OIDC callback and registers a normalized User account
- **GIVEN** an unexpired `oauth_authorization_requests` row exists for `state` with matching `browser_binding_hash` for the browser's `tayt_oauth_state` cookie, and the OIDC provider returns an authorization `code` whose token exchange yields a valid JWKS-signed ID Token with matching `nonce`, valid `aud`/`azp`, `email_verified = true`, a previously unseen `(provider_id, subject)`, and a previously unseen email address
- **WHEN** the browser requests `GET /api/auth/callback/google?code=...&state=...` with its `tayt_oauth_state` cookie
- **THEN** `:server` deletes the `oauth_authorization_requests` row on first use after verifying `browser_binding_hash`, verifies the ID Token outside any open database transaction, atomically inserts rows into `tayt_user.users`, `tayt_user.user_profiles`, `tayt_user.user_emails`, `tayt_user.user_email_verifications`, `tayt_user.user_primary_emails`, `tayt_admin.oauth_identities`, `tayt_admin.instance_admins` (when the verified email matches `tayt.admin.bootstrap-emails`), `tayt_admin.user_sessions`, and `tayt_admin.user_session_factors` (`factor = 'FACTOR_AUTHORIZATION_CODE'`) without storing Google access or refresh tokens, sets an `HttpOnly; SameSite=Lax; Path=/` session cookie containing the raw session token (storing only its SHA-256 `token_hash` in PostgreSQL), expires `tayt_oauth_state` (`Max-Age=0`), rotates/clears the pre-login CSRF cookie per `csrf.spa()`, and responds with HTTP `302` redirecting to `/`

#### Scenario: Returning Google User signs in without duplicating identity or User rows
- **GIVEN** an existing **User** is already bound to `(provider_id, subject)` in `tayt_admin.oauth_identities`
- **WHEN** that **User** completes a new `GET /api/auth/callback/google` flow with a matching `tayt_oauth_state` cookie and a valid ID Token for the same `(provider_id, subject)`
- **THEN** `:server` resolves the existing `user_id`, idempotently ensures `tayt_admin.instance_admins` contains `user_id` if the **User**'s verified email matches `tayt.admin.bootstrap-emails`, creates fresh rows in `tayt_admin.user_sessions` and `tayt_admin.user_session_factors` (`factor = 'FACTOR_AUTHORIZATION_CODE'`) without creating duplicate `users` or `oauth_identities` rows, sets the `HttpOnly; SameSite=Lax; Path=/` session cookie, expires `tayt_oauth_state` (`Max-Age=0`), and responds with HTTP `302` redirecting to `/`

#### Scenario: Unseen OIDC subject with already-registered email is rejected with 409 Conflict
- **GIVEN** an existing **User** already owns an email address in `tayt_user.user_emails`
- **WHEN** a browser completes `GET /api/auth/callback/google` with a valid, unexpired handshake and a verified ID Token for a distinct `(provider_id, subject)` presenting that same email address
- **THEN** `:server` MUST NOT link the new `(provider_id, subject)` to the existing **User**, creates zero new `users`, `oauth_identities`, `user_sessions`, or `user_session_factors` rows, sets no session cookie, expires `tayt_oauth_state` (`Max-Age=0`), and responds with an OpenAPI-valid HTTP `409` `application/problem+json` conflict error

#### Scenario: Replayed, expired, tampered, cross-browser Login CSRF, or unverified-email OIDC callbacks are rejected
- **GIVEN** a callback request arrives at `GET /api/auth/callback/google` with a missing, unknown, already-consumed, or expired `state`, a missing or mismatched `tayt_oauth_state` browser correlation cookie (`browser_binding_hash` mismatch), a mismatched ID Token `nonce`/`iss`/`aud`/`azp`/signature, an upstream OAuth error parameter, or `email_verified` not equal to `true`
- **WHEN** `:server` processes the callback
- **THEN** `:server` creates zero `users`, `oauth_identities`, `user_sessions`, or `user_session_factors` rows, sets no authenticated session cookie, expires `tayt_oauth_state` (`Max-Age=0`) only when the failure belongs to a consumed initiating handshake (leaving any unrelated active login correlation cookie untouched), and responds with an OpenAPI-valid HTTP `400` or `401` `application/problem+json` error

#### Scenario: Upstream OIDC discovery, token, or JWKS outage returns 503 ProblemDetail
- **GIVEN** an unexpired `oauth_authorization_requests` row and matching `tayt_oauth_state` cookie exist, and the upstream OIDC discovery, token, or JWKS endpoint is unreachable or returns a 5xx server failure
- **WHEN** `:server` processes `GET /api/auth/callback/google`
- **THEN** `:server` creates zero session or session-factor rows, expires `tayt_oauth_state` (`Max-Age=0`), and responds with HTTP `503` and an OpenAPI-valid `application/problem+json` error

### Requirement: Explicit session revocation and cookie clearing on logout
Spring Security's logout endpoint at `POST /api/auth/logout` SHALL enforce `http.csrf(csrf -> csrf.spa())` (`XSRF-TOKEN` / `X-XSRF-TOKEN`) alongside same-origin `Origin` / `Sec-Fetch-Site` checks, delete `token_hash` from `tayt_admin.user_sessions` (cascading `user_session_factors`), clear the session and CSRF cookies, and respond idempotently with HTTP `204`.

#### Scenario: Authenticated User signs out and invalidates their server-side session
- **GIVEN** an authenticated **User** has an active session in `tayt_admin.user_sessions` (with factor metadata in `tayt_admin.user_session_factors`), its corresponding browser session cookie, and a valid `XSRF-TOKEN` cookie
- **WHEN** the client sends a same-origin `POST /api/auth/logout` request carrying those cookies and a matching `X-XSRF-TOKEN` header
- **THEN** `:server` deletes the session row from `tayt_admin.user_sessions` (and its cascaded `tayt_admin.user_session_factors` rows), emits `Set-Cookie` expiring the session cookie immediately, clears/rotates the CSRF token cookie, and responds with HTTP `204`, after which replaying the old session cookie on `GET /api/auth/session` returns `"authenticated": false`

#### Scenario: Cross-site POST to /api/auth/logout is rejected
- **GIVEN** a client attempts `POST /api/auth/logout` either without a valid `XSRF-TOKEN` / `X-XSRF-TOKEN` pair or with `Sec-Fetch-Site: cross-site` or a mismatched `Origin` header
- **WHEN** `:server`'s `SecurityFilterChain` evaluates CSRF and request origin protections
- **THEN** `:server` rejects the request with HTTP `403` `application/problem+json` without mutating session state

### Requirement: Spring Security 7 SecurityFilterChain session resolution, FactorGrantedAuthority persistence, and SPA CSRF protection
The `:server` **Module Composition Root** SHALL configure an explicit Spring Security 7 `SecurityFilterChain` (`proxyBeanMethods = false`, container `HttpSession` disabled) backed by a database `SecurityContextRepository` (`tayt_admin.user_sessions` and `tayt_admin.user_session_factors`), `http.csrf(csrf -> csrf.spa())` paired with `Origin` / `Sec-Fetch-Site` checks, security headers, and RFC 9457 `401`/`403` `ProblemDetail` handlers.

#### Scenario: Active session cookie populates SecurityContext with TaytAuthenticatedPrincipal and persisted FactorGrantedAuthority timestamps
- **GIVEN** an authenticated **User** holds an active, unexpired `tayt_session` cookie whose SHA-256 `token_hash` exists in `tayt_admin.user_sessions` alongside a `FACTOR_AUTHORIZATION_CODE` row and `issued_at` timestamp in `tayt_admin.user_session_factors`
- **WHEN** a request targeting `GET /api/auth/session` or `/api/v1/*` passes through `:server`'s `SecurityFilterChain`
- **THEN** `SecurityContextRepository` resolves the **User**'s internal UUIDv7 `UserId` and external UUIDv4 `PublicUserId` into a **Null-Marked** `TaytAuthenticatedPrincipal` without creating a Servlet `HttpSession` and restores each persisted `FactorGrantedAuthority` with its original `issued_at` timestamp on the authenticated `SecurityContext`

#### Scenario: Safe GET request issues SPA XSRF-TOKEN cookie and mutating request without valid X-XSRF-TOKEN is rejected with 403 ProblemDetail
- **GIVEN** `:server` configures Spring Security 7 `http.csrf(csrf -> csrf.spa())`
- **WHEN** a client first sends `GET /api/auth/session` and subsequently sends `POST /api/auth/logout`, `POST /api/v1/users/me:completeOnboarding`, `PATCH /api/v1/users/me/profile`, `POST /api/v1/studios`, `POST /api/v1/studioInvites`, `POST /api/v1/studioInvites:inspect`, `POST /api/v1/studioInvites/{studioInvite}:revoke`, `POST /api/v1/studioRequests`, `POST /api/v1/studioRequests/{studioRequest}:cancel`, `POST /api/v1/studioRequests/{studioRequest}:approve`, or `POST /api/v1/studioRequests/{studioRequest}:reject` without a matching `X-XSRF-TOKEN` header (or without the `XSRF-TOKEN` cookie)
- **THEN** `GET /api/auth/session` emits a non-`HttpOnly`, `SameSite=Lax; Path=/` `XSRF-TOKEN` cookie (`Secure` when `publicBaseUrl` uses `https://`), and the mutating request lacking a valid `X-XSRF-TOKEN` header fails closed at the filter chain with HTTP `403`, `Content-Type: application/problem+json`, an `X-Trace-Id` **Correlation ID** header matching `^[0-9a-f]{32}$`, and zero session, **Profile**, **Studio**, invite, or request state mutations

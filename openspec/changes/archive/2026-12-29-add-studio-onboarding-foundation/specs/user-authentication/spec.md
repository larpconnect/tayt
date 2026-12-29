## MODIFIED Requirements

### Requirement: Spec-first OpenAPI 3.1 contract for browser-for-frontend authentication endpoints
The `:api` module SHALL define closed JSON schemas (`additionalProperties: false`), `X-XSRF-TOKEN` mutation headers, optional `X-Trace-Id` **Correlation ID** headers, and `GET /api/auth/session` (including `instanceAdmin` and `studioRegistration` policy metadata) in `openapi.json`, while `:server`'s `SecurityFilterChain` SHALL expose `/api/auth/login/google`, `/api/auth/callback/google`, and `/api/auth/logout` with split route parity.

#### Scenario: Signed-out session inspection returns unauthenticated 200 JSON
- **GIVEN** a client sends `GET /api/auth/session` without a session cookie or with an unknown, expired, or revoked session cookie
- **WHEN** `:server` evaluates the current session state through `SecurityFilterChain` and `AuthController`
- **THEN** `:server` responds with HTTP `200`, `Content-Type: application/json`, an `X-Trace-Id` header matching `^[0-9a-f]{32}$`, and an OpenAPI-valid JSON payload reporting `"authenticated": false` and whether Google sign-in is currently enabled, clearing any stale session cookie without returning HTTP `401`

#### Scenario: Signed-in session inspection returns authenticated User Profile and primary email
- **GIVEN** a **User** holds an active, unexpired session cookie matching a `token_hash` in `tayt_admin.user_sessions`
- **WHEN** the client sends `GET /api/auth/session` with that cookie
- **THEN** `SecurityFilterChain` resolves the authenticated principal (`UserId` and `PublicUserId`) via `tayt_admin.user_sessions` and `tayt_admin.user_session_factors`, `:server` loads the **User**'s external UUIDv4 `public_id`, **Profile** display name, primary email, own-user `tayt_admin.user_onboarding_completions` presence, own-user `tayt_admin.instance_admins` presence, and own-user `tayt_user.studio_admins` count from `tayt_user` under Row-Level Security, and `:server` responds with HTTP `200`, `Content-Type: application/json`, an `X-Trace-Id` header matching `^[0-9a-f]{32}$`, and an OpenAPI-valid JSON payload reporting `"authenticated": true`, the **User**'s UUIDv4 `id` (`public_id`, never exposing internal UUIDv7 `users.id`), `displayName`, `primaryEmail`, `onboardingCompleted`, `instanceAdmin`, and `studioRegistration` (`mode`, `maxOwnedStudiosPerUser`, `ownedStudioCount`, `canCreateStudio`)

#### Scenario: Authentication redirects, logouts, and ProblemDetail errors emit OpenAPI-valid X-Trace-Id headers
- **GIVEN** `:server`'s `SecurityFilterChain` processes `GET /api/auth/login/google`, `GET /api/auth/callback/google`, or `POST /api/auth/logout` resulting in a `302` redirect, `204` logout, or `400`/`401`/`403`/`409`/`500`/`503` `application/problem+json` response
- **WHEN** OpenAPI wire validation inspects the response headers and payload
- **THEN** every response conforms to `openapi.json` and carries an `X-Trace-Id` header matching `^[0-9a-f]{32}$` equal to the **Correlation ID** recorded in `:server`'s structured logs

#### Scenario: OpenAPI route-parity guard verifies all /api/auth/* endpoints
- **GIVEN** `:api` registers its Spring MVC request mappings (`GET /healthz`, `GET /api/auth/session`, and `/api/v1/*`) and `:server` wires its `SecurityFilterChain` ceremony endpoints (`GET /api/auth/login/google`, `GET /api/auth/callback/google`, and `POST /api/auth/logout`)
- **WHEN** the OpenAPI route-parity checks execute during `./gradlew :api:check` and `./gradlew :server:check`
- **THEN** `:api` verifies one-to-one parity between registered Spring MVC routes and all non-ceremony `openapi.json` routes, and `:server` verifies one-to-one parity between `(Spring MVC routes ∪ declared SecurityFilterChain ceremony routes)` (`GET /healthz`, `GET /api/auth/session`, `GET /api/auth/login/google`, `GET /api/auth/callback/google`, `POST /api/auth/logout`, `GET /api/v1/users/{user}/profile`, `PATCH /api/v1/users/{user}/profile`, `POST /api/v1/users/{user}:completeOnboarding`, `GET /api/v1/pronounPresets`, `GET /api/v1/pronounPresets/{pronounPreset}`, `POST /api/v1/studios`, `GET /api/v1/studios`, and `GET /api/v1/studios/{studio}`) and `openapi.json` with zero undocumented or overlapping routes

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

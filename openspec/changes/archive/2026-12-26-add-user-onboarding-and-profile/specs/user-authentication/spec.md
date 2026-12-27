## MODIFIED Requirements

### Requirement: Spec-first OpenAPI 3.1 contract for browser-for-frontend authentication endpoints
The `:api` module SHALL define closed JSON schemas (`additionalProperties: false`), optional `X-Trace-Id` **Correlation ID** headers, and explicit Spring MVC controllers in `openapi.json` for `GET /api/auth/session`, `GET /api/auth/login/google`, `GET /api/auth/callback/google`, and `POST /api/auth/logout`, enforcing one-to-one route parity across `:api` controllers and wire conformance across all responses and RFC 9457 `ProblemDetail` errors.

#### Scenario: Signed-out session inspection returns unauthenticated 200 JSON
- **GIVEN** a client sends `GET /api/auth/session` without a session cookie or with an unknown, expired, or revoked session cookie
- **WHEN** `:server` evaluates the current session state
- **THEN** `:server` responds with HTTP `200`, `Content-Type: application/json`, an `X-Trace-Id` header matching `^[0-9a-f]{32}$`, and an OpenAPI-valid JSON payload reporting `"authenticated": false` and whether Google sign-in is currently enabled, clearing any stale session cookie without returning HTTP `401`

#### Scenario: Signed-in session inspection returns authenticated User Profile and primary email
- **GIVEN** a **User** holds an active, unexpired session cookie matching a `token_hash` in `tayt_admin.user_sessions`
- **WHEN** the client sends `GET /api/auth/session` with that cookie
- **THEN** `:server` resolves the internal UUIDv7 `user_id` via `tayt_admin.user_sessions`, loads the **User**'s external UUIDv4 `public_id`, **Profile** display name, primary email, and own-user `tayt_admin.user_onboarding_completions` presence from `tayt_user` under Row-Level Security, and responds with HTTP `200`, `Content-Type: application/json`, an `X-Trace-Id` header matching `^[0-9a-f]{32}$`, and an OpenAPI-valid JSON payload reporting `"authenticated": true` and the **User**'s UUIDv4 `id` (`public_id`, never exposing the internal UUIDv7 `users.id`), `displayName`, `primaryEmail`, and boolean `onboardingCompleted`

#### Scenario: Authentication redirects, logouts, and ProblemDetail errors emit OpenAPI-valid X-Trace-Id headers
- **GIVEN** `:server` processes `GET /api/auth/login/google`, `GET /api/auth/callback/google`, or `POST /api/auth/logout` resulting in a `302` redirect, `204` logout, or `400`/`401`/`403`/`409`/`500`/`503` `application/problem+json` response
- **WHEN** OpenAPI wire validation inspects the response headers and payload
- **THEN** every response conforms to `openapi.json` and carries an `X-Trace-Id` header matching `^[0-9a-f]{32}$` equal to the **Correlation ID** recorded in `:server`'s structured logs

#### Scenario: OpenAPI route-parity guard verifies all /api/auth/* endpoints
- **GIVEN** `:api` registers its public Spring MVC request mappings
- **WHEN** the OpenAPI route-parity verification runs during `./gradlew :api:check`
- **THEN** `GET /healthz`, `GET /api/auth/session`, `GET /api/auth/login/google`, `GET /api/auth/callback/google`, `POST /api/auth/logout`, `GET /api/v1/users/{user}/profile`, `PATCH /api/v1/users/{user}/profile`, `POST /api/v1/users/{user}:completeOnboarding`, `GET /api/v1/pronounPresets`, and `GET /api/v1/pronounPresets/{pronounPreset}` match `openapi.json` one-to-one with zero undocumented routes

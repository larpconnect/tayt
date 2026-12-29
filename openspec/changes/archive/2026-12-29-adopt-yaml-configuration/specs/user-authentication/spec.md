## MODIFIED Requirements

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

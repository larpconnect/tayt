Feature: Google OIDC browser authentication, 3NF-5NF identity persistence, and RLS isolation
  Visitors sign in with Google through the HAProxy Front Door Proxy using OIDC PKCE S256,
  nonce, and RS256 JWKS verification, persist normalized identity records across tayt_user
  and tayt_admin with forced Row-Level Security, land first-time users on the post-auth
  onboarding gate in headless Chromium, and revoke sessions cleanly on sign-out.

  Rule: Unauthenticated visitors see the signed-out welcome view and OpenAPI-valid session state

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Unauthenticated visitor sees the signed-out welcome view and unauthenticated session response
      When an unauthenticated visitor loads the web shell in headless Chromium
      And an unauthenticated client queries the authentication session API
      Then headless Chromium renders the signed-out welcome view with a Google sign-in link and healthy status
      And the session API returns OpenAPI-valid unauthenticated JSON with Google login enabled

  Rule: Clicking Sign in with Google completes OIDC PKCE verification, persists normalized records, and renders the onboarding gate

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: First-time Google visitor signs in via headless Chromium, lands on onboarding, and persists 3NF-5NF identity records
      Given authentication state is clean and the Google OIDC identity is "Alice Vane" with email "Alice.Vane@Example.org" and subject "google-sub-alice-001"
      When the visitor clicks Sign in with Google in headless Chromium
      Then headless Chromium renders the post-authentication onboarding view pre-filled with "Alice Vane" and all 8 pronoun quick-pick chips
      And the browser holds an HttpOnly SameSite Lax session cookie backed by a hashed database session
      And the authenticated session API returns OpenAPI-valid JSON exposing a UUIDv4 user id distinct from the internal UUIDv7 primary key with onboardingCompleted false
      And PostgreSQL persists complete 3NF-5NF identity, email verification, OAuth, and consumed handshake records for "alice.vane@example.org"

    @tier1
    Scenario: Returning Google user signs in again without duplicating user or OAuth identity rows
      Given authentication state is clean and the Google OIDC identity is "Alice Vane" with email "Alice.Vane@Example.org" and subject "google-sub-alice-001"
      And the visitor has completed an initial Google sign-in in headless Chromium
      When the same Google user completes a second sign-in in a fresh headless Chromium session
      Then PostgreSQL retains exactly 1 user and 1 OAuth identity row while recording 2 active sessions for "alice.vane@example.org"

    @tier1
    Scenario: Second Google OIDC subject with an already-registered email is rejected with 409 Conflict without linking accounts
      Given authentication state is clean and "Alice Vane" has signed in via OIDC with email "Alice.Vane@Example.org" and subject "google-sub-alice-001"
      When a second Google OIDC subject "google-sub-alice-002" attempts to sign in with verified email "ALICE.VANE@example.org" for "Alice Vane"
      Then the callback fails with OpenAPI-valid status 409 problem details, clears tayt_oauth_state, and leaves exactly 1 user, 1 OAuth identity, and 1 session

  Rule: PostgreSQL schema ACLs and forced Row-Level Security strictly isolate user identity and onboarding records

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Database role tayt_user respects secret tayt_admin denials, read-only presets, own-row RLS, and write boundaries
      Given authentication state is clean and two distinct Google users have signed in and completed onboarding through headless Chromium
      When PostgreSQL schema ACLs and forced Row-Level Security policies are audited as role tayt_user
      Then role tayt_user is denied access to secret tayt_admin authentication tables while reading all 8 seeded pronoun presets
      And role tayt_user sees zero userland and onboarding rows when tayt.current_user_id is unset
      And role tayt_user sees exclusively each user's own rows when scoped via transaction-local tayt.current_user_id
      And role tayt_user can update its own profile details while denied writes to identity, preset, onboarding completion, and other users' tables

  Rule: Signing out revokes the server session, clears the browser cookie, and returns to the signed-out view

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Authenticated user signs out from the onboarding view in headless Chromium and invalidates their session cookie
      Given authentication state is clean and the Google OIDC identity is "Alice Vane" with email "Alice.Vane@Example.org" and subject "google-sub-alice-001"
      And the visitor has completed an initial Google sign-in in headless Chromium
      When the authenticated user clicks Sign out in headless Chromium
      Then headless Chromium transitions back to the signed-out welcome view without a session cookie
      And the revoked session is deleted from PostgreSQL and rejected as unauthenticated by the session API

  Rule: Invalid OIDC callbacks, Login CSRF, upstream outages, cross-site logout attempts, and credential-free Compose configs obey security contracts

    @tier2
    Scenario: Unknown OIDC callback state returns OpenAPI-valid 401 problem details
      Given the serving stack is running and ready behind the Front Door Proxy
      And authentication state is clean
      When an external client sends an OIDC callback with an unknown state parameter
      Then the callback fails with OpenAPI-valid status 401 problem details without setting cookies and persists zero users or sessions

    @tier2
    Scenario: OIDC callback missing or mismatching the tayt_oauth_state cookie is rejected without invalidating the initiating browser
      Given the serving stack is running and ready behind the Front Door Proxy
      And authentication state is clean and the Google OIDC identity is "Alice Vane" with email "Alice.Vane@Example.org" and subject "google-sub-alice-001"
      When an HTTP client initiates Google login and follows the OIDC authorization redirect
      And an attacker submits that OIDC callback without the tayt_oauth_state cookie and with a mismatched cookie
      Then both forged callbacks fail with OpenAPI-valid status 401 problem details without issuing a session cookie or persisting records
      And the original browser presenting its real tayt_oauth_state cookie can still redeem the callback to sign in

    @tier2
    Scenario: Front Door Proxy preserves OpenAPI-valid 503 problem details when the upstream OIDC token endpoint returns 503
      Given the serving stack is running and ready behind the Front Door Proxy
      And authentication state is clean and the OIDC stub token endpoint is configured to return HTTP 503
      When an HTTP client completes a full OIDC login and callback through the Front Door Proxy
      Then the Front Door Proxy preserves OpenAPI-valid status 503 problem details without persisting records and the OIDC stub resets cleanly

    @tier2
    Scenario: Configured issuer mismatch fails closed with 503 when identities exist
      Given the serving stack is running and ready behind the Front Door Proxy
      And authentication state is clean and "Alice Vane" has signed in via OIDC with email "Alice.Vane@Example.org" and subject "google-sub-alice-001"
      And the Google OAuth provider issuer URI in PostgreSQL is mismatched and the server restarts cold
      When an external client initiates Google login through the Front Door Proxy
      Then Google login fails closed with OpenAPI-valid status 503 problem details, creates zero authorization requests, and keeps the provider issuer URI immutable

    @tier2
    Scenario: Replaying an already-consumed OIDC callback state returns OpenAPI-valid 401 problem details without creating a new session
      Given the serving stack is running and ready behind the Front Door Proxy
      And authentication state is clean and the Google OIDC identity is "Alice Vane" with email "Alice.Vane@Example.org" and subject "google-sub-alice-001"
      When an HTTP client completes a valid OIDC login and callback and then replays the exact same callback with the same tayt_oauth_state cookie
      Then the replayed callback fails with OpenAPI-valid status 401 problem details without issuing a new session

    @tier2
    Scenario: OIDC callback with an unverified email claim returns OpenAPI-valid 401 problem details and persists no records
      Given the serving stack is running and ready behind the Front Door Proxy
      And authentication state is clean and the Google OIDC identity has an unverified email "unverified@example.org" and subject "google-sub-unverified-001"
      When an HTTP client completes a full OIDC login and callback through the Front Door Proxy
      Then the callback fails with OpenAPI-valid status 401 problem details, clears tayt_oauth_state, and persists zero users or sessions

    @tier2
    Scenario: OIDC callback with a tampered ID token nonce returns OpenAPI-valid 401 problem details and persists no records
      Given the serving stack is running and ready behind the Front Door Proxy
      And authentication state is clean and the Google OIDC identity returns a tampered nonce for email "tampered@example.org" and subject "google-sub-tampered-001"
      When an HTTP client completes a full OIDC login and callback through the Front Door Proxy
      Then the callback fails with OpenAPI-valid status 401 problem details, clears tayt_oauth_state, and persists zero users or sessions

    @tier2
    Scenario: Cross-site POST to logout is rejected with OpenAPI-valid 403 problem details without revoking the session
      Given the serving stack is running and ready behind the Front Door Proxy
      And authentication state is clean and the Google OIDC identity is "Alice Vane" with email "Alice.Vane@Example.org" and subject "google-sub-alice-001"
      And the visitor has completed an initial Google sign-in in headless Chromium
      When a cross-site client posts to logout with the active session cookie
      Then the logout attempt fails with OpenAPI-valid status 403 problem details and leaves the active session intact

    @tier2
    Scenario: Same-site POST to logout without Origin is rejected with OpenAPI-valid 403 problem details without revoking the session
      Given the serving stack is running and ready behind the Front Door Proxy
      And authentication state is clean and the Google OIDC identity is "Alice Vane" with email "Alice.Vane@Example.org" and subject "google-sub-alice-001"
      And the visitor has completed an initial Google sign-in in headless Chromium
      When a same-site client posts to logout with Sec-Fetch-Site same-site and no Origin header
      Then the logout attempt fails with OpenAPI-valid status 403 problem details and leaves the active session intact

    @tier2
    Scenario: Same-origin POST to logout enforces XSRF-TOKEN double-submit before revoking the session and cascading factors
      Given the serving stack is running and ready behind the Front Door Proxy
      And authentication state is clean and "Alice Vane" has signed in via OIDC with email "Alice.Vane@Example.org" and subject "google-sub-alice-001"
      When a same-origin HTTP client posts to logout without X-XSRF-TOKEN and with a mismatched X-XSRF-TOKEN
      Then both invalid CSRF logout attempts fail with OpenAPI-valid status 403 problem details leaving the session and factors intact
      And posting to logout with the matching XSRF-TOKEN cookie and X-XSRF-TOKEN header succeeds with 204 and cascades factor deletion

    @tier2
    Scenario: Compose configuration validates cleanly without optional Google OIDC credentials
      When Docker Compose evaluates compose.yaml without optional Google OIDC environment variables
      Then Compose configuration succeeds without error

## MODIFIED Requirements

### Requirement: Distinct signed-out and signed-in web views synchronized with /api/auth/session
The `:frontend` SolidJS web **App** shell (`frontend/src/`) SHALL consume OpenAPI-generated TypeScript types for `/api/auth/*` and `/api/v1/*`, echo the `XSRF-TOKEN` SPA CSRF cookie in `X-XSRF-TOKEN` on mutating `POST` and `PATCH` requests, and render signed-out welcome, post-authentication onboarding (`onboardingCompleted: false`), and signed-in workspace (`onboardingCompleted: true`) views under strict CSP.

#### Scenario: Unauthenticated visitor sees the signed-out welcome view with Sign in with Google link
- **GIVEN** the web **App** shell loads in a browser while `GET /healthz` returns HTTP `200` `{"status": "UP"}` and `GET /api/auth/session` returns HTTP `200` reporting `"authenticated": false` and `"googleLoginEnabled": true`
- **WHEN** the initial health and session checks settle
- **THEN** the page renders the signed-out welcome view containing an accessible "Sign in with Google" link targeting `/api/auth/login/google`, retains `<header>`, `<main>`, and `"UP"` health indicator visibility, and does not render onboarding or signed-in workspace details or a "Sign out" button

#### Scenario: Newly authenticated User sees the post-authentication onboarding view with pre-filled display name and pronoun quick-pick chips
- **GIVEN** a newly authenticated **User** loads the web **App** shell while `GET /healthz` returns HTTP `200` `{"status": "UP"}`, `GET /api/auth/session` returns HTTP `200` reporting `"authenticated": true` and `"onboardingCompleted": false` (alongside an `XSRF-TOKEN` cookie), and `GET /api/v1/pronounPresets` returns the seeded quick-pick presets
- **WHEN** the initial session and preset fetches settle and the **User** selects a quick-pick pronoun chip (or types custom pronouns), enters an optional multi-line background bio, and submits onboarding
- **THEN** the page first renders the distinct onboarding view (`data-testid="onboarding-view"`) pre-filling **Display name** from the session, rendering the quick-pick chips (`he/him`, `she/her`, `they/them`, `she/they`, `he/they`, `xe/xem/xyr`, `ask`, `any`) plus a "Sign out" control, and upon submission echoes the `XSRF-TOKEN` cookie value in `X-XSRF-TOKEN` on `POST /api/v1/users/me:completeOnboarding` and transitions into the signed-in workspace view displaying the saved `displayName`, `pronouns`, and `background`

#### Scenario: Authenticated User sees the distinct signed-in workspace view and can sign out
- **GIVEN** an authenticated **User** loads the web **App** shell while `GET /healthz` returns HTTP `200` `{"status": "UP"}` and `GET /api/auth/session` returns HTTP `200` reporting `"authenticated": true` and `"onboardingCompleted": true` with the **User**'s `displayName`, `primaryEmail`, and an `XSRF-TOKEN` cookie
- **WHEN** `GET /api/v1/users/me/profile` settles, the **User** optionally activates **"Edit profile"** to save changes via `PATCH /api/v1/users/me/profile`, and subsequently activates "Sign out"
- **THEN** the page renders the distinct signed-in workspace view displaying the **User**'s `displayName`, `primaryEmail`, any saved `pronouns` and `background`, **"Edit profile"**, and "Sign out" (omitting the signed-out "Sign in with Google" prompt), echoes `XSRF-TOKEN` in `X-XSRF-TOKEN` on `PATCH /api/v1/users/me/profile?updateMask=displayName,pronouns,background`, and upon activating "Sign out" echoes `XSRF-TOKEN` in `X-XSRF-TOKEN` on `POST /api/auth/logout` and transitions cleanly back to the signed-out welcome view

#### Scenario: Backend outage degrades health display to DOWN without unhandled auth console errors
- **GIVEN** the web **App** shell loads in a browser while `:server` is stopped or degraded (`GET /healthz` returns HTTP `500` `{"status": "DOWN"}` or fails)
- **WHEN** the application shell handles the degraded backend state
- **THEN** the page renders service status `"DOWN"` in the health indicator without throwing unhandled JavaScript errors or unexpected severe browser console errors

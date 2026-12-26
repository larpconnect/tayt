## ADDED Requirements

### Requirement: Distinct signed-out and signed-in web views synchronized with /api/auth/session
The `:frontend` SolidJS web **App** shell (`frontend/src/`) SHALL consume OpenAPI-generated TypeScript types for `GET /api/auth/session` and `POST /api/auth/logout` to render distinct signed-out welcome and signed-in workspace views—displaying "Sign in with Google" when signed out and the **User**'s **Profile** `displayName`, `primaryEmail`, and "Sign out" action when signed in—while preserving `<header>`, `<main>`, live `/healthz` status, and strict CSP compliance.

#### Scenario: Unauthenticated visitor sees the signed-out welcome view with Sign in with Google link
- **GIVEN** the web **App** shell loads in a browser while `GET /healthz` returns HTTP `200` `{"status": "UP"}` and `GET /api/auth/session` returns HTTP `200` reporting `"authenticated": false` and `"googleLoginEnabled": true`
- **WHEN** the initial health and session checks settle
- **THEN** the page renders the signed-out welcome view containing an accessible "Sign in with Google" link targeting `/api/auth/login/google`, retains `<header>`, `<main>`, and `"UP"` health indicator visibility, and does not render signed-in workspace details or a "Sign out" button

#### Scenario: Authenticated User sees the distinct signed-in workspace view and can sign out
- **GIVEN** an authenticated **User** loads the web **App** shell while `GET /healthz` returns HTTP `200` `{"status": "UP"}` and `GET /api/auth/session` returns HTTP `200` reporting `"authenticated": true` with the **User**'s `displayName` and `primaryEmail`
- **WHEN** the initial session check settles and the **User** subsequently activates "Sign out"
- **THEN** the page first renders the distinct signed-in workspace view displaying the **User**'s `displayName`, `primaryEmail`, and "Sign out" control (omitting the signed-out "Sign in with Google" prompt), and upon activating "Sign out" sends `POST /api/auth/logout` and transitions cleanly back to the signed-out welcome view

#### Scenario: Backend outage degrades health display to DOWN without unhandled auth console errors
- **GIVEN** the web **App** shell loads in a browser while `:server` is stopped or degraded (`GET /healthz` returns HTTP `500` `{"status": "DOWN"}` or fails)
- **WHEN** the application shell handles the degraded backend state
- **THEN** the page renders service status `"DOWN"` in the health indicator without throwing unhandled JavaScript errors or unexpected severe browser console errors

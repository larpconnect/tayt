# studio-onboarding Specification

## Purpose
Defines YAML-bootstrapped **Instance Admin** reconciliation and session capability metadata, instance-level `ADMIN_ONLY` and `SELF_SERVE` **Studio** registration modes, race-free per-**User** ownership quotas, optional **Instance Admin** `ownerEmail` delegation, non-UUID `[a-z]` kebab-case **Studio** **Aliases**, and spec-first Google AIP `/api/v1/studios` creation, paginated listing, and dual `public_id`/**Alias** retrieval for **Tayt** (**Skein**).

## Requirements

### Requirement: YAML-bootstrapped Instance Admin reconciliation and session capability metadata
The `:server` application SHALL idempotently reconcile verified **Users** matching `tayt.admin.bootstrap-emails` into `tayt_admin.instance_admins` at startup and upon OIDC sign-in, and `GET /api/auth/session` SHALL expose `instanceAdmin` and `studioRegistration` (`mode`, `maxOwnedStudiosPerUser`, `ownedStudioCount`, `canCreateStudio`) read under `tayt_user` Row-Level Security.

#### Scenario: Existing verified User matching bootstrap-emails is granted Instance Admin at startup
- **GIVEN** a verified **User** account already exists with email `ops@example.org` in `tayt_user.user_emails` and `tayt_user.user_email_verifications`, and `tayt.admin.bootstrap-emails` includes `OPS@example.org`
- **WHEN** `:server` completes startup reconciliation and that **User** queries `GET /api/auth/session`
- **THEN** `tayt_admin.instance_admins` contains an idempotent row for that **User**, and `GET /api/auth/session` returns HTTP `200` with `user.instanceAdmin: true` and `studioRegistration.canCreateStudio: true` regardless of whether `tayt.studios.registration.mode` is `ADMIN_ONLY` or `SELF_SERVE`

#### Scenario: Newly signing-in verified User matching bootstrap-emails becomes an Instance Admin on first OIDC login
- **GIVEN** `tayt.admin.bootstrap-emails` includes `founder@example.org` before any **User** with that email has signed in
- **WHEN** a visitor completes Google OIDC sign-in (`GET /api/auth/callback/google`) presenting a verified ID Token for `founder@example.org` and subsequently requests `GET /api/auth/session`
- **THEN** `:server` provisions the **User** and records their `tayt_admin.instance_admins` grant before issuing the authenticated redirect, and `GET /api/auth/session` reports `user.instanceAdmin: true` and `studioRegistration.canCreateStudio: true`

#### Scenario: Regular User session metadata reflects active registration mode, onboarding gate, and remaining ownership quota
- **GIVEN** an authenticated non-**Instance Admin** **User** queries `GET /api/auth/session`
- **WHEN** `:server` evaluates `tayt.studios.registration.mode` (`ADMIN_ONLY` or `SELF_SERVE`), `tayt.studios.registration.max-owned-studios-per-user`, the **User**'s `onboardingCompleted` state, and the count of own-row `tayt_user.studio_admins` records under `tayt_user` Row-Level Security
- **THEN** `GET /api/auth/session` reports `user.instanceAdmin: false`, `studioRegistration.mode`, `studioRegistration.maxOwnedStudiosPerUser`, `studioRegistration.ownedStudioCount`, and `studioRegistration.canCreateStudio: true` only when `mode` is `SELF_SERVE`, `onboardingCompleted` is `true`, and `ownedStudioCount < maxOwnedStudiosPerUser`

### Requirement: Spec-first OpenAPI 3.1 Studio creation with registration modes, ownership quotas, and owner delegation
The `:api` and `:server` modules SHALL expose `POST /api/v1/studios` defined in `openapi.json`, enforcing `X-XSRF-TOKEN` SPA CSRF protection, `ADMIN_ONLY` and `SELF_SERVE` mode authorization, completed **User** onboarding, race-free `max-owned-studios-per-user` quotas via `SELECT ... FOR NO KEY UPDATE`, optional **Instance Admin** `ownerEmail` delegation, and non-UUID `[a-z]` kebab-case **Aliases**.

#### Scenario: Onboarded regular User creates a Studio in SELF_SERVE mode within their ownership quota
- **GIVEN** `tayt.studios.registration.mode` is `SELF_SERVE` with `max-owned-studios-per-user: 3`, and an authenticated non-**Instance Admin** **User** with `onboardingCompleted: true` currently owns fewer than `3` **Studios**
- **WHEN** the client sends a same-origin `POST /api/v1/studios` request with a valid `X-XSRF-TOKEN` header, `displayName: "Emerald Troupe"`, `alias: "emerald-troupe"`, and optional `description: " Pacific Northwest parlour larps\r\n"`
- **THEN** `:server` locks the **User** row (`SELECT id FROM tayt_user.users WHERE id = ? FOR NO KEY UPDATE`), inserts `tayt_user.studios` (UUIDv7 `id`, UUIDv4 `public_id`), `tayt_user.studio_descriptions` (`\n`-normalized), and `tayt_user.studio_admins`, and responds with HTTP `201`, `Location: /api/v1/studios/<public_id>`, `name: "studios/<public_id>"`, `alias: "emerald-troupe"`, and `viewerIsStudioAdmin: true`

#### Scenario: Regular User cannot create a Studio when mode is ADMIN_ONLY or User onboarding is incomplete
- **GIVEN** an authenticated non-**Instance Admin** **User** either has `onboardingCompleted: false` or `tayt.studios.registration.mode` is `ADMIN_ONLY`
- **WHEN** the client sends `POST /api/v1/studios` with a valid CSRF token and payload
- **THEN** `:server` creates zero `studios`, `studio_descriptions`, or `studio_admins` rows and responds with an OpenAPI-valid HTTP `403` `application/problem+json` error

#### Scenario: Regular User exceeding max-owned-studios-per-user is rejected with 409 Conflict even under concurrent requests
- **GIVEN** `tayt.studios.registration.mode` is `SELF_SERVE` with `max-owned-studios-per-user: 2` and an onboarded non-**Instance Admin** **User** already owns `1` **Studio**
- **WHEN** two concurrent `POST /api/v1/studios` requests with distinct valid **Aliases** arrive for that **User**
- **THEN** per-**User** row locking serializes the quota check so at most one request succeeds with HTTP `201` (bringing total owned **Studios** to `2`) and the remaining request fails closed with an OpenAPI-valid HTTP `409` `application/problem+json` quota-exceeded response

#### Scenario: Instance Admin creates a Studio in ADMIN_ONLY mode, bypasses self-serve quotas, and delegates initial ownership via ownerEmail
- **GIVEN** `tayt.studios.registration.mode` is `ADMIN_ONLY`, an authenticated **Instance Admin** already owns `3` or more **Studios**, and a verified **User** exists with email `director@example.org`
- **WHEN** the **Instance Admin** sends `POST /api/v1/studios` with `displayName: "Raven Collective"`, `alias: "raven-collective"`, and `ownerEmail: "director@example.org"`
- **THEN** `:server` creates the **Studio**, assigns the `director@example.org` **User** as initial **Studio Admin** in `tayt_user.studio_admins`, and returns HTTP `201` (`viewerIsStudioAdmin: false` when the **Instance Admin** is distinct from `ownerEmail`), whereas supplying an unregistered `ownerEmail` fails closed with HTTP `404` `application/problem+json` and supplying `ownerEmail` as a non-**Instance Admin** fails closed with HTTP `403` `application/problem+json`

#### Scenario: Invalid, reserved, duplicate, or UUID-shaped Studio Aliases are rejected
- **GIVEN** an authorized **User** submits `POST /api/v1/studios`
- **WHEN** `alias` starts with a digit (`"1st-guild"`), contains uppercase or invalid punctuation (`"Bad_Slug"`), matches a reserved route token (`"admin"`, `"api"`, `"me"`, `"new"`, `"studios"`), matches an `8-4-4-4-12` or `32`-character lowercase hex UUID shape (such as `"a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d"` or `"abcdef0123456789abcdef0123456789"`), or collides with an existing **Studio**'s `alias`
- **THEN** `:server` rejects malformed, reserved, or UUID-shaped **Aliases** with HTTP `400` `application/problem+json` and rejects duplicate **Aliases** with HTTP `409` `application/problem+json` without creating a **Studio**

### Requirement: Paginated Studio listing and unambiguous dual UUIDv4 public_id or Alias retrieval under Row-Level Security
The `:api` and `:server` modules SHALL expose `GET /api/v1/studios` (supporting `mine`, `pageSize`, and `pageToken`) and `GET /api/v1/studios/{studio}` executing strictly on the `@Primary` `tayt_user` Row-Level Security pool, resolving `{studio}` in `O(1)` by either UUIDv4 `public_id` or `[a-z]` non-UUID **Alias** and canonicalizing `"name"` to `"studios/<public_id>"`.

#### Scenario: Authenticated User lists their own Studios and browses the Studio directory with cursor pagination
- **GIVEN** three **Studios** exist in `tayt_user.studios`, and the authenticated **User** is recorded in `tayt_user.studio_admins` for two of them
- **WHEN** the client requests `GET /api/v1/studios?mine=true` and `GET /api/v1/studios?pageSize=2`
- **THEN** `GET /api/v1/studios?mine=true` returns only the two **Studios** owned by the caller (each with `viewerIsStudioAdmin: true`), `GET /api/v1/studios?pageSize=2` returns two directory **Studios** (`viewerIsStudioAdmin: true` on owned rows and `false` on others, without exposing other **Users**' `studio_admins` memberships) plus a `nextPageToken` that retrieves the remaining **Studio**, and unauthenticated requests fail closed with HTTP `401` `application/problem+json`

#### Scenario: Studio lookup succeeds identically by UUIDv4 public_id or non-UUID Alias and returns 404 when unknown
- **GIVEN** an authenticated **User** and an existing **Studio** with UUIDv4 `public_id` `<public_id>` and `alias` `"emerald-troupe"`
- **WHEN** the client requests `GET /api/v1/studios/<public_id>`, `GET /api/v1/studios/emerald-troupe`, and `GET /api/v1/studios/missing-troupe`
- **THEN** both `GET /api/v1/studios/<public_id>` and `GET /api/v1/studios/emerald-troupe` return HTTP `200` with the same OpenAPI-valid `Studio` payload whose canonical `"name"` is `"studios/<public_id>"` and `"alias"` is `"emerald-troupe"`, `GET /api/v1/studios/missing-troupe` returns HTTP `404` `application/problem+json`, and supplying a non-UUIDv4 UUID (such as the internal UUIDv7 `studios.id`) returns HTTP `400` or `404` `application/problem+json` without leaking internal keys

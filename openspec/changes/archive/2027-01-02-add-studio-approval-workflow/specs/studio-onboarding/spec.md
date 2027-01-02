## ADDED Requirements

### Requirement: Spec-first Google AIP Studio request submission, cross-table Alias reservation, requester cancellation, and dual-reason Instance Admin moderation
The `:api` and `:server` modules SHALL expose `POST /api/v1/studioRequests` and `POST /api/v1/studioRequests/{studioRequest}:cancel` for onboarded **Users**, `GET /api/v1/studioRequests` (own-row `mine=true` on `@Primary` `tayt_user` RLS and global moderation queue for **Instance Admins** on `@AdminDatabase`), and `POST /api/v1/studioRequests/{studioRequest}:approve` and `:reject` (supporting both requester-visible `sharedReason` and admin-only `privateReason`) for **Instance Admins**.

#### Scenario: Onboarded regular User submits a Studio request in ADMIN_APPROVAL mode within open-request and combined ownership limits, reserving the Alias cross-table
- **GIVEN** `tayt.studios.registration.mode` is `ADMIN_APPROVAL` with `max-owned-studios-per-user: 3` and `max-open-requests-per-user: 1`, and an authenticated onboarded **User** currently owns fewer than `3` **Studios** and has `0` `PENDING` **Studio** requests
- **WHEN** the client sends `POST /api/v1/studioRequests` with a valid `X-XSRF-TOKEN` header, `displayName: "Lantern Guild"`, `alias: "lantern-guild"`, optional `description: "Chamber larps"`, and optional `requestNote: "Monthly runs in Seattle"`
- **THEN** `:server` locks the caller `tayt_user.users` row `FOR NO KEY UPDATE`, reserves `"lantern-guild"` in `tayt_admin.reserved_studio_aliases` and `tayt_admin.studio_request_open_aliases` (so concurrent `POST /api/v1/studioRequests` or `POST /api/v1/studios` attempts for `"lantern-guild"` fail closed with HTTP `409` `application/problem+json`), inserts `tayt_admin.studio_requests` plus optional `studio_request_descriptions` and `studio_request_notes`, and responds with HTTP `201`, `Location: /api/v1/studioRequests/<uuidv7>`, and `StudioRequest` (`name: "studioRequests/<uuidv7>"`, `state: "PENDING"`, `alias: "lantern-guild"`), whereas non-`ADMIN_APPROVAL` modes or un-onboarded **Users** fail closed with HTTP `403` and exceeding `max-open-requests-per-user` or `ownedStudioCount + openRequestCount >= max-owned-studios-per-user` fails closed with HTTP `409` `application/problem+json`

#### Scenario: Requester cancels their own PENDING Studio request, releasing the reserved Alias and open-request quota slot
- **GIVEN** an onboarded **User** holds a `PENDING` **Studio** request `studioRequests/<uuidv7>` reserving `alias: "lantern-guild"`
- **WHEN** that **User** sends `POST /api/v1/studioRequests/<uuidv7>:cancel` with `X-XSRF-TOKEN`
- **THEN** `:server` locks `tayt_admin.studio_requests` `FOR NO KEY UPDATE`, deletes `studio_request_open_aliases` and `reserved_studio_aliases` for `"lantern-guild"` (freeing `"lantern-guild"` for immediate reuse while preserving historical `requested_alias` on `studio_requests`), records `tayt_admin.studio_request_cancellations`, and responds with HTTP `200` (`state: "CANCELLED"`), whereas another non-**Instance Admin** **User** attempting `:cancel` receives HTTP `403` and cancelling an already-terminal request receives HTTP `409` `application/problem+json`

#### Scenario: Instance Admin approves a PENDING Studio request unconditionally, materializing an active Studio and transferring the reserved Alias
- **GIVEN** a `PENDING` **Studio** request `studioRequests/<uuidv7>` exists for `requested_by_user_id` with `displayName: "Lantern Guild"`, `alias: "lantern-guild"`, and optional `description` (even if the requester subsequently acquired additional **Studios** via invite redemption)
- **WHEN** an authenticated **Instance Admin** sends `POST /api/v1/studioRequests/<uuidv7>:approve` with `X-XSRF-TOKEN`
- **THEN** `:server` atomically deletes `studio_request_open_aliases` while transferring the `reserved_studio_aliases` reservation to a new `tayt_user.studios` row (UUIDv7 `id`, UUIDv4 `public_id`), optional `tayt_user.studio_descriptions`, and `tayt_user.studio_admins (studio_id, requested_by_user_id)`, records `tayt_admin.studio_request_approvals` and `tayt_admin.studio_request_approval_actors`, and responds with HTTP `200` reporting `state: "APPROVED"`, `approvedStudio: "studios/<public_id>"`, and `approvedStudioAlias: "lantern-guild"`

#### Scenario: Instance Admin rejects a PENDING Studio request with separate sharedReason and admin-only privateReason, freeing the Alias without leaking private notes or moderator identity
- **GIVEN** a `PENDING` **Studio** request `studioRequests/<uuidv7>` exists reserving `alias: "lantern-guild"`
- **WHEN** an authenticated **Instance Admin** sends `POST /api/v1/studioRequests/<uuidv7>:reject` with `X-XSRF-TOKEN`, optional `sharedReason` (`"Please submit under your full troupe name"`, `<= 500` characters), and optional `privateReason` (`"Matched prior moderation ticket #42"`, `<= 1000` characters), and subsequently the requesting **User** calls `GET /api/v1/studioRequests?mine=true` while an **Instance Admin** calls `GET /api/v1/studioRequests`
- **THEN** `:server` deletes `studio_request_open_aliases` and `reserved_studio_aliases` (freeing `"lantern-guild"`), records `studio_request_rejections`, `studio_request_rejection_actors`, `studio_request_shared_rejection_reasons`, and `studio_request_private_rejection_reasons`, `GET /api/v1/studioRequests?mine=true` (executing on `@Primary` `tayt_user` RLS) returns `state: "REJECTED"` and `sharedRejectionReason` while omitting `privateRejectionReason` and deciding-admin identity, and **Instance Admin** `GET /api/v1/studioRequests` (executing on `@AdminDatabase`) returns requester identity, `sharedRejectionReason`, `privateRejectionReason`, and deciding-admin attribution

## MODIFIED Requirements

### Requirement: YAML-bootstrapped Instance Admin reconciliation and session capability metadata
The `:server` application SHALL idempotently reconcile verified **Users** matching `tayt.admin.bootstrap-emails` into `tayt_admin.instance_admins` at startup and upon OIDC sign-in, and `GET /api/auth/session` SHALL expose `instanceAdmin` and `studioRegistration` (`mode` across all four modes, ownership and open-request limits/counts, `canCreateStudio`, and `canRequestStudio`) read under `tayt_user` Row-Level Security.

#### Scenario: Existing verified User matching bootstrap-emails is granted Instance Admin at startup
- **GIVEN** a verified **User** account already exists with email `ops@example.org` in `tayt_user.user_emails` and `tayt_user.user_email_verifications`, and `tayt.admin.bootstrap-emails` includes `OPS@example.org`
- **WHEN** `:server` completes startup reconciliation and that **User** queries `GET /api/auth/session`
- **THEN** `tayt_admin.instance_admins` contains an idempotent row for that **User**, and `GET /api/auth/session` returns HTTP `200` with `user.instanceAdmin: true` and `studioRegistration.canCreateStudio: true` regardless of whether `tayt.studios.registration.mode` is `ADMIN_ONLY`, `INVITE_ONLY`, `ADMIN_APPROVAL`, or `SELF_SERVE`

#### Scenario: Newly signing-in verified User matching bootstrap-emails becomes an Instance Admin on first OIDC login
- **GIVEN** `tayt.admin.bootstrap-emails` includes `founder@example.org` before any **User** with that email has signed in
- **WHEN** a visitor completes Google OIDC sign-in (`GET /api/auth/callback/google`) presenting a verified ID Token for `founder@example.org` and subsequently requests `GET /api/auth/session`
- **THEN** `:server` provisions the **User** and records their `tayt_admin.instance_admins` grant before issuing the authenticated redirect, and `GET /api/auth/session` reports `user.instanceAdmin: true` and `studioRegistration.canCreateStudio: true`

#### Scenario: Regular User session metadata reflects active registration mode, onboarding gate, and remaining ownership quota
- **GIVEN** an authenticated non-**Instance Admin** **User** queries `GET /api/auth/session`
- **WHEN** `:server` evaluates `tayt.studios.registration.mode` (`ADMIN_ONLY`, `INVITE_ONLY`, `ADMIN_APPROVAL`, or `SELF_SERVE`), `tayt.studios.registration.max-owned-studios-per-user`, `tayt.studios.registration.max-open-requests-per-user`, the **User**'s `onboardingCompleted` state, own-row `tayt_user.studio_admins` count, and own-row `tayt_admin.studio_request_open_aliases` count under `tayt_user` Row-Level Security
- **THEN** `GET /api/auth/session` reports `user.instanceAdmin: false`, `studioRegistration.mode`, `maxOwnedStudiosPerUser`, `ownedStudioCount`, `maxOpenRequestsPerUser`, `openRequestCount`, `canCreateStudio: true` only when `mode` is `SELF_SERVE`, `onboardingCompleted` is `true`, and `ownedStudioCount < maxOwnedStudiosPerUser`, and `canRequestStudio: true` only when `mode` is `ADMIN_APPROVAL`, `onboardingCompleted` is `true`, `openRequestCount < maxOpenRequestsPerUser`, and `ownedStudioCount + openRequestCount < maxOwnedStudiosPerUser`

### Requirement: Spec-first OpenAPI 3.1 Studio creation with registration modes, ownership quotas, and owner delegation
The `:api` and `:server` modules SHALL expose `POST /api/v1/studios` defined in `openapi.json`, enforcing `X-XSRF-TOKEN` CSRF protection, four-mode registration authorization (`ADMIN_ONLY`, `INVITE_ONLY`, `ADMIN_APPROVAL`, `SELF_SERVE`), optional single-use `inviteToken` redemption, completed **User** onboarding, race-free `FOR NO KEY UPDATE` ownership quotas, optional **Instance Admin** `ownerEmail` delegation, and cross-table non-UUID `[a-z]` **Alias** uniqueness.

#### Scenario: Onboarded regular User creates a Studio in SELF_SERVE mode within their ownership quota
- **GIVEN** `tayt.studios.registration.mode` is `SELF_SERVE` with `max-owned-studios-per-user: 3`, and an authenticated non-**Instance Admin** **User** with `onboardingCompleted: true` currently owns fewer than `3` **Studios**
- **WHEN** the client sends a same-origin `POST /api/v1/studios` request with a valid `X-XSRF-TOKEN` header, `displayName: "Emerald Troupe"`, `alias: "emerald-troupe"`, and optional `description: " Pacific Northwest parlour larps\r\n"`
- **THEN** `:server` locks the **User** row (`SELECT id FROM tayt_user.users WHERE id = ? FOR NO KEY UPDATE`), reserves `"emerald-troupe"` in `tayt_admin.reserved_studio_aliases`, inserts `tayt_user.studios` (UUIDv7 `id`, UUIDv4 `public_id`), `tayt_user.studio_descriptions` (`\n`-normalized), and `tayt_user.studio_admins`, and responds with HTTP `201`, `Location: /api/v1/studios/<public_id>`, `name: "studios/<public_id>"`, `alias: "emerald-troupe"`, and `viewerIsStudioAdmin: true`

#### Scenario: Regular User cannot create a Studio when mode is ADMIN_ONLY or User onboarding is incomplete
- **GIVEN** an authenticated non-**Instance Admin** **User** either has `onboardingCompleted: false` or `tayt.studios.registration.mode` is `ADMIN_ONLY`, `INVITE_ONLY`, or `ADMIN_APPROVAL`
- **WHEN** the client sends `POST /api/v1/studios` without an `inviteToken` (or with a valid `inviteToken` while `onboardingCompleted` is `false`)
- **THEN** `:server` creates zero `studios`, `studio_descriptions`, `studio_admins`, or `studio_invite_redemptions` rows (leaving any valid invite unconsumed when `onboardingCompleted` is `false`) and responds with an OpenAPI-valid HTTP `403` `application/problem+json` error

#### Scenario: Onboarded User redeems a single-use inviteToken across any registration mode, bypassing self-serve quota while counting toward total owned Studios
- **GIVEN** an active, unrevoked, unexpired invite exists in `tayt_admin.studio_invites` (either unrestricted or restricted to the caller's verified email), and an onboarded non-**Instance Admin** **User** submits `POST /api/v1/studios` with `inviteToken` while `tayt.studios.registration.mode` is `INVITE_ONLY`, `ADMIN_ONLY`, `ADMIN_APPROVAL`, or `SELF_SERVE` (even if the **User** already owns `max-owned-studios-per-user` **Studios**)
- **WHEN** `:server` processes `POST /api/v1/studios` (including when two concurrent redemption requests race for the same `inviteToken`)
- **THEN** `:server` atomically locks the invite row `FOR NO KEY UPDATE`, creates the **Studio** without queuing an approval request, assigns the caller in `tayt_user.studio_admins`, and records `tayt_admin.studio_invite_redemptions` in a single `@AdminDatabase` transaction returning HTTP `201` for exactly one request while any second concurrent or replay attempt fails closed with HTTP `409` `application/problem+json`, and the resulting `tayt_user.studio_admins` row counts naturally toward `ownedStudioCount` on subsequent uninvited `SELF_SERVE` or `ADMIN_APPROVAL` checks

#### Scenario: Unknown, expired, revoked, email-mismatched, or ownerEmail-combined inviteToken submissions fail closed without consuming valid state
- **GIVEN** an onboarded **User** submits `POST /api/v1/studios` carrying `inviteToken`
- **WHEN** `inviteToken` is combined with `ownerEmail`, fails syntax validation, does not match any `token_sha256` row, is restricted to a different verified email than the caller's, or has already been redeemed, revoked, or expired (or the requested **Studio** `alias` collides with an existing **Studio** or `PENDING` **Studio** request)
- **THEN** `:server` rejects `inviteToken` + `ownerEmail` or malformed tokens with HTTP `400`, unknown tokens with HTTP `404`, email-mismatched tokens with HTTP `403`, and expired/revoked/already-redeemed tokens or duplicate/pending-reserved **Aliases** with HTTP `409` `application/problem+json`, rolling back the transaction so an otherwise usable invite remains unredeemed if **Alias** reservation fails

#### Scenario: Regular User exceeding max-owned-studios-per-user is rejected with 409 Conflict even under concurrent requests
- **GIVEN** `tayt.studios.registration.mode` is `SELF_SERVE` with `max-owned-studios-per-user: 2` and an onboarded non-**Instance Admin** **User** already owns `1` **Studio**
- **WHEN** two concurrent uninvited `POST /api/v1/studios` requests with distinct valid **Aliases** arrive for that **User**
- **THEN** per-**User** row locking serializes the quota check so at most one request succeeds with HTTP `201` (bringing total owned **Studios** to `2`) and the remaining request fails closed with an OpenAPI-valid HTTP `409` `application/problem+json` quota-exceeded response

#### Scenario: Instance Admin creates a Studio in ADMIN_ONLY mode, bypasses self-serve quotas, and delegates initial ownership via ownerEmail
- **GIVEN** `tayt.studios.registration.mode` is `ADMIN_ONLY`, `INVITE_ONLY`, or `ADMIN_APPROVAL`, an authenticated **Instance Admin** already owns `3` or more **Studios**, and a verified **User** exists with email `director@example.org`
- **WHEN** the **Instance Admin** sends `POST /api/v1/studios` without `inviteToken` and with `displayName: "Raven Collective"`, `alias: "raven-collective"`, and `ownerEmail: "director@example.org"`
- **THEN** `:server` creates the **Studio**, assigns the `director@example.org` **User** as initial **Studio Admin** in `tayt_user.studio_admins`, and returns HTTP `201` (`viewerIsStudioAdmin: false` when the **Instance Admin** is distinct from `ownerEmail`), whereas supplying an unregistered `ownerEmail` fails closed with HTTP `404` `application/problem+json` and supplying `ownerEmail` as a non-**Instance Admin** fails closed with HTTP `403` `application/problem+json`

#### Scenario: Invalid, reserved, duplicate, or UUID-shaped Studio Aliases are rejected
- **GIVEN** an authorized **User** submits `POST /api/v1/studios` (with or without `inviteToken`)
- **WHEN** `alias` starts with a digit (`"1st-guild"`), contains uppercase or invalid punctuation (`"Bad_Slug"`), matches a reserved route token (`"admin"`, `"api"`, `"me"`, `"new"`, `"studios"`), matches an `8-4-4-4-12` or `32`-character lowercase hex UUID shape (such as `"a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d"` or `"abcdef0123456789abcdef0123456789"`), or collides with an existing **Studio**'s `alias` or a `PENDING` **Studio** request's reserved `alias`
- **THEN** `:server` rejects malformed, reserved, or UUID-shaped **Aliases** with HTTP `400` `application/problem+json` and rejects duplicate or pending-reserved **Aliases** with HTTP `409` `application/problem+json` without creating a **Studio** or consuming any submitted `inviteToken`

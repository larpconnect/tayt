# studio-onboarding Specification

## Purpose
Defines YAML-bootstrapped **Instance Admin** reconciliation and session capability metadata, instance-level `ADMIN_ONLY` and `SELF_SERVE` **Studio** registration modes, race-free per-**User** ownership quotas, optional **Instance Admin** `ownerEmail` delegation, non-UUID `[a-z]` kebab-case **Studio** **Aliases**, and spec-first Google AIP `/api/v1/studios` creation, paginated listing, and dual `public_id`/**Alias** retrieval for **Tayt** (**Skein**).

## Requirements

### Requirement: YAML-bootstrapped Instance Admin reconciliation and session capability metadata
The `:server` application SHALL idempotently reconcile verified **Users** matching `tayt.admin.bootstrap-emails` into `tayt_admin.instance_admins` at startup and upon OIDC sign-in, and `GET /api/auth/session` SHALL expose `instanceAdmin` and `studioRegistration` (`mode` in `ADMIN_ONLY` | `INVITE_ONLY` | `SELF_SERVE`, `maxOwnedStudiosPerUser`, `ownedStudioCount`, `canCreateStudio`) read under `tayt_user` Row-Level Security.

#### Scenario: Existing verified User matching bootstrap-emails is granted Instance Admin at startup
- **GIVEN** a verified **User** account already exists with email `ops@example.org` in `tayt_user.user_emails` and `tayt_user.user_email_verifications`, and `tayt.admin.bootstrap-emails` includes `OPS@example.org`
- **WHEN** `:server` completes startup reconciliation and that **User** queries `GET /api/auth/session`
- **THEN** `tayt_admin.instance_admins` contains an idempotent row for that **User**, and `GET /api/auth/session` returns HTTP `200` with `user.instanceAdmin: true` and `studioRegistration.canCreateStudio: true` regardless of whether `tayt.studios.registration.mode` is `ADMIN_ONLY`, `INVITE_ONLY`, or `SELF_SERVE`

#### Scenario: Newly signing-in verified User matching bootstrap-emails becomes an Instance Admin on first OIDC login
- **GIVEN** `tayt.admin.bootstrap-emails` includes `founder@example.org` before any **User** with that email has signed in
- **WHEN** a visitor completes Google OIDC sign-in (`GET /api/auth/callback/google`) presenting a verified ID Token for `founder@example.org` and subsequently requests `GET /api/auth/session`
- **THEN** `:server` provisions the **User** and records their `tayt_admin.instance_admins` grant before issuing the authenticated redirect, and `GET /api/auth/session` reports `user.instanceAdmin: true` and `studioRegistration.canCreateStudio: true`

#### Scenario: Regular User session metadata reflects active registration mode, onboarding gate, and remaining ownership quota
- **GIVEN** an authenticated non-**Instance Admin** **User** queries `GET /api/auth/session`
- **WHEN** `:server` evaluates `tayt.studios.registration.mode` (`ADMIN_ONLY`, `INVITE_ONLY`, or `SELF_SERVE`), `tayt.studios.registration.max-owned-studios-per-user`, the **User**'s `onboardingCompleted` state, and the count of own-row `tayt_user.studio_admins` records under `tayt_user` Row-Level Security
- **THEN** `GET /api/auth/session` reports `user.instanceAdmin: false`, `studioRegistration.mode`, `studioRegistration.maxOwnedStudiosPerUser`, `studioRegistration.ownedStudioCount`, and `studioRegistration.canCreateStudio: true` only when `mode` is `SELF_SERVE`, `onboardingCompleted` is `true`, and `ownedStudioCount < maxOwnedStudiosPerUser` (reporting `canCreateStudio: false` for uninvited creation in both `ADMIN_ONLY` and `INVITE_ONLY` modes while still permitting valid `inviteToken` redemption on `POST /api/v1/studios`)

### Requirement: Spec-first OpenAPI 3.1 Studio creation with registration modes, ownership quotas, and owner delegation
The `:api` and `:server` modules SHALL expose `POST /api/v1/studios` defined in `openapi.json`, enforcing `X-XSRF-TOKEN` SPA CSRF protection, `ADMIN_ONLY` / `INVITE_ONLY` / `SELF_SERVE` mode authorization, optional single-use `inviteToken` redemption across all modes, completed **User** onboarding, race-free `max-owned-studios-per-user` quotas via `SELECT ... FOR NO KEY UPDATE`, optional **Instance Admin** `ownerEmail` delegation, and non-UUID `[a-z]` kebab-case **Aliases**.

#### Scenario: Onboarded regular User creates a Studio in SELF_SERVE mode within their ownership quota
- **GIVEN** `tayt.studios.registration.mode` is `SELF_SERVE` with `max-owned-studios-per-user: 3`, and an authenticated non-**Instance Admin** **User** with `onboardingCompleted: true` currently owns fewer than `3` **Studios**
- **WHEN** the client sends a same-origin `POST /api/v1/studios` request with a valid `X-XSRF-TOKEN` header, `displayName: "Emerald Troupe"`, `alias: "emerald-troupe"`, and optional `description: " Pacific Northwest parlour larps\r\n"`
- **THEN** `:server` locks the **User** row (`SELECT id FROM tayt_user.users WHERE id = ? FOR NO KEY UPDATE`), inserts `tayt_user.studios` (UUIDv7 `id`, UUIDv4 `public_id`), `tayt_user.studio_descriptions` (`\n`-normalized), and `tayt_user.studio_admins`, and responds with HTTP `201`, `Location: /api/v1/studios/<public_id>`, `name: "studios/<public_id>"`, `alias: "emerald-troupe"`, and `viewerIsStudioAdmin: true`

#### Scenario: Regular User cannot create a Studio when mode is ADMIN_ONLY or User onboarding is incomplete
- **GIVEN** an authenticated non-**Instance Admin** **User** either has `onboardingCompleted: false` or `tayt.studios.registration.mode` is `ADMIN_ONLY` or `INVITE_ONLY`
- **WHEN** the client sends `POST /api/v1/studios` without an `inviteToken` (or with a valid `inviteToken` while `onboardingCompleted` is `false`)
- **THEN** `:server` creates zero `studios`, `studio_descriptions`, `studio_admins`, or `studio_invite_redemptions` rows (leaving any valid invite unconsumed when `onboardingCompleted` is `false`) and responds with an OpenAPI-valid HTTP `403` `application/problem+json` error

#### Scenario: Onboarded User redeems a single-use inviteToken across any registration mode, bypassing self-serve quota while counting toward total owned Studios
- **GIVEN** an active, unrevoked, unexpired invite exists in `tayt_admin.studio_invites` (either unrestricted or restricted to the caller's verified email), and an onboarded non-**Instance Admin** **User** submits `POST /api/v1/studios` with `inviteToken` while `tayt.studios.registration.mode` is `INVITE_ONLY`, `ADMIN_ONLY`, or `SELF_SERVE` (even if the **User** already owns `max-owned-studios-per-user` **Studios**)
- **WHEN** `:server` processes `POST /api/v1/studios` (including when two concurrent redemption requests race for the same `inviteToken`)
- **THEN** `:server` atomically locks the invite row `FOR NO KEY UPDATE`, creates the **Studio**, assigns the caller in `tayt_user.studio_admins`, and records `tayt_admin.studio_invite_redemptions` in a single `@AdminDatabase` transaction returning HTTP `201` for exactly one request while any second concurrent or replay attempt fails closed with HTTP `409` `application/problem+json`, and the resulting `tayt_user.studio_admins` row counts naturally toward `ownedStudioCount` on subsequent uninvited `SELF_SERVE` attempts

#### Scenario: Unknown, expired, revoked, email-mismatched, or ownerEmail-combined inviteToken submissions fail closed without consuming valid state
- **GIVEN** an onboarded **User** submits `POST /api/v1/studios` carrying `inviteToken`
- **WHEN** `inviteToken` is combined with `ownerEmail`, fails syntax validation, does not match any `token_sha256` row, is restricted to a different verified email than the caller's, or has already been redeemed, revoked, or expired (or the requested **Studio** `alias` collides with an existing **Studio**)
- **THEN** `:server` rejects `inviteToken` + `ownerEmail` or malformed tokens with HTTP `400`, unknown tokens with HTTP `404`, email-mismatched tokens with HTTP `403`, and expired/revoked/already-redeemed tokens or duplicate **Aliases** with HTTP `409` `application/problem+json`, rolling back the transaction so an otherwise usable invite remains unredeemed if **Alias** insertion fails

#### Scenario: Regular User exceeding max-owned-studios-per-user is rejected with 409 Conflict even under concurrent requests
- **GIVEN** `tayt.studios.registration.mode` is `SELF_SERVE` with `max-owned-studios-per-user: 2` and an onboarded non-**Instance Admin** **User** already owns `1` **Studio**
- **WHEN** two concurrent uninvited `POST /api/v1/studios` requests with distinct valid **Aliases** arrive for that **User**
- **THEN** per-**User** row locking serializes the quota check so at most one request succeeds with HTTP `201` (bringing total owned **Studios** to `2`) and the remaining request fails closed with an OpenAPI-valid HTTP `409` `application/problem+json` quota-exceeded response

#### Scenario: Instance Admin creates a Studio in ADMIN_ONLY mode, bypasses self-serve quotas, and delegates initial ownership via ownerEmail
- **GIVEN** `tayt.studios.registration.mode` is `ADMIN_ONLY` or `INVITE_ONLY`, an authenticated **Instance Admin** already owns `3` or more **Studios**, and a verified **User** exists with email `director@example.org`
- **WHEN** the **Instance Admin** sends `POST /api/v1/studios` without `inviteToken` and with `displayName: "Raven Collective"`, `alias: "raven-collective"`, and `ownerEmail: "director@example.org"`
- **THEN** `:server` creates the **Studio**, assigns the `director@example.org` **User** as initial **Studio Admin** in `tayt_user.studio_admins`, and returns HTTP `201` (`viewerIsStudioAdmin: false` when the **Instance Admin** is distinct from `ownerEmail`), whereas supplying an unregistered `ownerEmail` fails closed with HTTP `404` `application/problem+json` and supplying `ownerEmail` as a non-**Instance Admin** fails closed with HTTP `403` `application/problem+json`

#### Scenario: Invalid, reserved, duplicate, or UUID-shaped Studio Aliases are rejected
- **GIVEN** an authorized **User** submits `POST /api/v1/studios` (with or without `inviteToken`)
- **WHEN** `alias` starts with a digit (`"1st-guild"`), contains uppercase or invalid punctuation (`"Bad_Slug"`), matches a reserved route token (`"admin"`, `"api"`, `"me"`, `"new"`, `"studios"`), matches an `8-4-4-4-12` or `32`-character lowercase hex UUID shape (such as `"a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d"` or `"abcdef0123456789abcdef0123456789"`), or collides with an existing **Studio**'s `alias`
- **THEN** `:server` rejects malformed, reserved, or UUID-shaped **Aliases** with HTTP `400` `application/problem+json` and rejects duplicate **Aliases** with HTTP `409` `application/problem+json` without creating a **Studio** or consuming any submitted `inviteToken`

### Requirement: Spec-first Google AIP Studio invite issuance, paginated listing, revocation, and non-PII preflight inspection
The `:api` and `:server` modules SHALL expose `POST /api/v1/studioInvites`, `GET /api/v1/studioInvites`, and `POST /api/v1/studioInvites/{studioInvite}:revoke` for **Instance Admins** and `POST /api/v1/studioInvites:inspect` for authenticated **Users**, storing only `SHA-256` digests in `tayt_admin` behind split, sum-bounded `@AdminDatabase` bulkheads (`tayt.studios.invites.*`, summed with `create` `< tayt.auth.admin.max-concurrency`).

#### Scenario: Instance Admin mints an unrestricted or email-restricted single-use Studio invite with an optional admin label
- **GIVEN** an authenticated **Instance Admin** holds an active session and a valid `XSRF-TOKEN` SPA CSRF cookie while `tayt.studios.registration.invite-ttl` is configured (defaulting to `7d`)
- **WHEN** the **Instance Admin** sends `POST /api/v1/studioInvites` with a matching `X-XSRF-TOKEN` header, optional `restrictedEmail` (`"Director@Example.org"`), and optional single-line `label` (`"For Emerald Troupe founder"`, `1..255` characters and strictly `< 256` characters)
- **THEN** `:server` generates a 256-bit Base64URL raw `inviteToken`, persists only its 32-byte `SHA-256` digest in `tayt_admin.studio_invites` alongside UUIDv7 `id`, `created_by_user_id`, `created_at`, `expires_at = created_at + inviteTtl`, normalized lowercase `tayt_admin.studio_invite_email_restrictions`, and trimmed `tayt_admin.studio_invite_labels`, and responds with HTTP `201`, `Location: /api/v1/studioInvites/<uuidv7>`, `studioInvite` (`name: "studioInvites/<uuidv7>"`, `state: "ACTIVE"`, `restrictedEmail: "director@example.org"`, `label: "For Emerald Troupe founder"`, `createTime`, `expireTime`), and the one-time raw `inviteToken`, whereas a non-**Instance Admin** caller or a `label` of `>= 256` characters or containing control characters fails closed with HTTP `403` or HTTP `400` `application/problem+json` respectively

#### Scenario: Instance Admin lists Studio invites with lifecycle states and revokes an unredeemed invite
- **GIVEN** an **Instance Admin** has minted multiple **Studio** invites in `tayt_admin.studio_invites` across active, expired, redeemed, and revoked lifecycles
- **WHEN** the **Instance Admin** requests `GET /api/v1/studioInvites?pageSize=2` (and follows `nextPageToken`) and sends `POST /api/v1/studioInvites/<active_invite_id>:revoke` with `X-XSRF-TOKEN`
- **THEN** `GET /api/v1/studioInvites` returns OpenAPI-valid paginated `StudioInvite` records (never containing raw `inviteToken` or `token_sha256` values) projecting `state` (`ACTIVE`, `REDEEMED`, `REVOKED`, or `EXPIRED`), `label`, `restrictedEmail`, `createTime`, `expireTime`, and any redeemed **Studio** canonical `"studios/<public_id>"` name and **Alias**, `POST /api/v1/studioInvites/<active_invite_id>:revoke` records `tayt_admin.studio_invite_revocations` idempotently and returns HTTP `200` with `state: "REVOKED"`, attempting `:revoke` on an already-redeemed invite fails closed with HTTP `409` `application/problem+json`, and non-**Instance Admin** requests to `GET /api/v1/studioInvites` or `:revoke` fail closed with HTTP `403` `application/problem+json`

#### Scenario: Authenticated User preflight-inspects a magic-link token without consuming it or leaking restrictedEmail or admin labels
- **GIVEN** an authenticated **User** sends `POST /api/v1/studioInvites:inspect` with a valid `X-XSRF-TOKEN` header and `{ "inviteToken": "<candidate>" }` while `:server` isolates `:inspect` under `tayt.studios.invites.inspect.max-concurrency` (default `1`) separately from **Instance Admin** `tayt.studios.invites.max-concurrency` (default `1`) and `tayt.studios.create.max-concurrency` (default `1`, combined sum strictly `< tayt.auth.admin.max-concurrency`)
- **WHEN** `:server` evaluates `<candidate>` against `tayt_admin.studio_invites` (and its `1:0..1` restriction, redemption, and revocation projections) and the caller's verified email address(es)
- **THEN** `:server` does not consume or mutate the invite and responds with HTTP `200` reporting `status` equal to `USABLE` (alongside `expireTime`), `EMAIL_MISMATCH`, `EXPIRED`, `ALREADY_REDEEMED`, `REVOKED`, or `INVALID_TOKEN`, while omitting `restrictedEmail`, `label`, creator identity, and redeemer identity from every `:inspect` response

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

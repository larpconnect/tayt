# user-onboarding-and-profile Specification

## Purpose
Defines the Google AIP-aligned `/api/v1` HTTP/JSON endpoints for **User** post-authentication onboarding completion (`POST /api/v1/users/{user}:completeOnboarding`), singleton **Profile** retrieval and masked updates (`GET` and `PATCH /api/v1/users/{user}/profile`) under `@Primary` `tayt_user` Row-Level Security, and bounded `Caffeine`-cached curated pronoun preset retrieval (`GET /api/v1/pronounPresets` and `GET /api/v1/pronounPresets/{pronounPreset}`) for **Tayt** (**Skein**).

## Requirements

### Requirement: Spec-first OpenAPI 3.1 contract for Google AIP-aligned /api/v1 onboarding, Profile, and PronounPreset endpoints
The `:api` module SHALL define closed JSON schemas (`additionalProperties: false`), `X-XSRF-TOKEN` mutation headers, optional `X-Trace-Id` **Correlation ID** headers, and explicit Spring MVC controllers in `openapi.json` for `/api/v1` **Profile**, onboarding, and `PronounPreset` routes, receiving `@AuthenticationPrincipal` (`TaytAuthenticatedPrincipal`), accepting `users/me` or UUIDv4 `public_id`, and emitting canonical AIP-122 `name` and AIP-142 `-Time` fields.

#### Scenario: Authenticated requests using users/me or canonical UUIDv4 return canonical AIP-122 resource names
- **GIVEN** an authenticated **User** whose external UUIDv4 `public_id` is `<public_id>` holds an active session cookie resolved by `:server`'s `SecurityFilterChain` into `TaytAuthenticatedPrincipal`
- **WHEN** the client sends `GET /api/v1/users/me/profile` or `GET /api/v1/users/<public_id>/profile`
- **THEN** `:server` responds with HTTP `200`, `Content-Type: application/json`, an `X-Trace-Id` header matching `^[0-9a-f]{32}$`, and an OpenAPI-valid `Profile` JSON object whose `"name"` field equals `"users/<public_id>/profile"` (never `"users/me/profile"` and never exposing internal UUIDv7 `users.id`), including `displayName`, RFC 3339 `updateTime`, and optional `pronouns` and `background` fields when present

#### Scenario: Unauthenticated or cross-user /api/v1 requests fail closed with ProblemDetail
- **GIVEN** a client either lacks a valid session cookie or presents a valid session cookie for one **User** while requesting `/api/v1/users/<other_public_id>/profile` or `/api/v1/users/<other_public_id>:completeOnboarding`
- **WHEN** `:server` evaluates filter-chain session authentication and resource authorization
- **THEN** unauthenticated requests fail closed at the `SecurityFilterChain` entry point with HTTP `401` `application/problem+json` (clearing any stale session cookie when present) before reaching controller business logic, and cross-user requests return HTTP `403` `application/problem+json` (or `400` when `{user}` is neither `me` nor a valid UUIDv4), each carrying an `X-Trace-Id` header matching `^[0-9a-f]{32}$` without leaking another **User**'s records

#### Scenario: Cross-site mutating requests to /api/v1 endpoints are rejected
- **GIVEN** an authenticated **User** holds an active session cookie and a client sends `PATCH /api/v1/users/me/profile` or `POST /api/v1/users/me:completeOnboarding` without a matching `XSRF-TOKEN` cookie and `X-XSRF-TOKEN` header, or with a `Sec-Fetch-Site` header other than `same-origin` (`cross-site`, `same-site`, or `none`), duplicate `Origin` or `Sec-Fetch-Site` headers, or a mismatched `Origin` header
- **WHEN** `:server`'s `SecurityFilterChain` evaluates SPA CSRF and pre-body same-origin mutation protections
- **THEN** `:server` rejects the request with HTTP `403` `application/problem+json` without reading the request body or mutating **Profile** or onboarding state

### Requirement: AIP-156 singleton Profile retrieval and masked PATCH updates under userland Row-Level Security
`PATCH /api/v1/users/{user}/profile` SHALL execute AIP-134 / AIP-161 partial updates for `@AuthenticationPrincipal` on the `@Primary` `tayt_user` RLS pool using optional `updateMask` (`displayName`, `pronouns`, `background`, or `*`), validating field lengths and line breaks, deleting `1:0..1` rows when cleared, with zero side effects on `tayt_admin.user_onboarding_completions`.

#### Scenario: Partial PATCH with updateMask updates selected Profile fields without wiping unmasked fields
- **GIVEN** an authenticated **User** has `displayName` `"Alice Vane"`, `pronouns` `"she/they"`, and `background` `"Nordic and parlor larp enthusiast."`
- **WHEN** the client sends a same-origin `PATCH /api/v1/users/me/profile?updateMask=pronouns` carrying a valid `XSRF-TOKEN` cookie, matching `X-XSRF-TOKEN` header, and body `{"pronouns": "they/them"}`
- **THEN** `:server` updates `tayt_user.user_profile_pronouns` inside a `@Primary` `tayt_user` RLS transaction, preserves `displayName` `"Alice Vane"` and `background` `"Nordic and parlor larp enthusiast."` untouched, and responds with HTTP `200` and the full updated `Profile` resource

#### Scenario: Clearing an optional Profile field via updateMask deletes its 1:0..1 database projection row
- **GIVEN** an authenticated **User** has persisted rows in both `tayt_user.user_profile_pronouns` and `tayt_user.user_profile_backgrounds`
- **WHEN** the client sends a same-origin `PATCH /api/v1/users/me/profile?updateMask=pronouns,background` carrying a valid `XSRF-TOKEN` / `X-XSRF-TOKEN` pair with body `{}` (or empty/whitespace-only strings for `pronouns` and `background`)
- **THEN** `:server` deletes the **User**'s rows from `tayt_user.user_profile_pronouns` and `tayt_user.user_profile_backgrounds` without storing `NULL` or blank strings and responds with HTTP `200` and a `Profile` resource omitting `pronouns` and `background`

#### Scenario: Multi-line background preserves normalized newlines while rejecting disallowed control characters and invalid masks
- **GIVEN** an authenticated **User** sends same-origin `PATCH /api/v1/users/me/profile` requests carrying valid `XSRF-TOKEN` / `X-XSRF-TOKEN` credentials
- **WHEN** one `application/json` request supplies a two-paragraph `background` containing `\r\n` line breaks within `2000` characters, and subsequent requests supply a blank `displayName`, control characters (ASCII C0/DEL/C1 such as `\u0000` in `background` or `\n` in `displayName`/`pronouns`), Unicode bidi override/isolate controls or `U+2028`/`U+2029` separators, trailing JSON tokens, an unknown `updateMask` field path, lengths exceeding `200` / `100` / `2000` characters, a non-`application/json` `Content-Type`, or a payload exceeding `32 KB`
- **THEN** the valid multi-line request succeeds with HTTP `200` storing `\n`-normalized paragraphs, while non-JSON media types fail closed with HTTP `415`, oversized payloads fail closed with HTTP `413`, and malformed or invalid payloads fail closed with HTTP `400` (`application/problem+json`) without mutating stored **Profile** rows

#### Scenario: PATCH /api/v1/users/{user}/profile does not mutate onboarding completion state
- **GIVEN** an authenticated **User** has not yet completed onboarding (`tayt_admin.user_onboarding_completions` has no row for `user_id`)
- **WHEN** the client sends a same-origin `PATCH /api/v1/users/me/profile` carrying valid `XSRF-TOKEN` / `X-XSRF-TOKEN` credentials and updating `displayName`
- **THEN** `:server` updates `tayt_user.user_profiles` via `@Primary` `tayt_user` RLS without inserting into `tayt_admin.user_onboarding_completions`, and `GET /api/auth/session` continues reporting `"onboardingCompleted": false`

### Requirement: AIP-136 CompleteOnboarding custom method with atomic admin lifecycle and Profile persistence
`POST /api/v1/users/{user}:completeOnboarding` SHALL validate `{ profile, updateMask? }` for `@AuthenticationPrincipal`, execute initial completion atomically across `tayt_user` **Profile** tables and `tayt_admin.user_onboarding_completions` (`ON CONFLICT DO NOTHING`) in one `@AdminDatabase` transaction, route replays via `@Primary` RLS preserving `completeTime`, and return HTTP `200` `CompleteOnboardingResponse`.

#### Scenario: First-time User completes onboarding with required display name and optional fields
- **GIVEN** a newly signed-in **User** has no row in `tayt_admin.user_onboarding_completions`
- **WHEN** the client sends a same-origin `POST /api/v1/users/me:completeOnboarding` carrying valid `XSRF-TOKEN` / `X-XSRF-TOKEN` credentials with `{"profile": {"displayName": "Rowan Vale", "pronouns": "xe/xem/xyr", "background": "Blackbox & murder mystery player.\nHappy to NPC."}}`
- **THEN** `:server` atomically updates `tayt_user.user_profiles`, upserts `tayt_user.user_profile_pronouns` and `tayt_user.user_profile_backgrounds`, and inserts `tayt_admin.user_onboarding_completions` in one `@AdminDatabase` transaction, responds with HTTP `200` containing canonical `profile` and RFC 3339 `completeTime`, and subsequent `GET /api/auth/session` calls report `"onboardingCompleted": true` and `"displayName": "Rowan Vale"`

#### Scenario: First-time User completes onboarding leaving optional pronouns and background blank
- **GIVEN** a newly signed-in **User** has no row in `tayt_admin.user_onboarding_completions`
- **WHEN** the client sends a same-origin `POST /api/v1/users/me:completeOnboarding` carrying valid `XSRF-TOKEN` / `X-XSRF-TOKEN` credentials with `{"profile": {"displayName": "Alice Vane"}}`
- **THEN** `:server` updates `tayt_user.user_profiles`, creates zero rows in `tayt_user.user_profile_pronouns` or `tayt_user.user_profile_backgrounds`, records `tayt_admin.user_onboarding_completions`, and responds with HTTP `200`, after which `GET /api/auth/session` reports `"onboardingCompleted": true`

#### Scenario: Retrying CompleteOnboarding is idempotent and preserves original completeTime
- **GIVEN** an authenticated **User** has already completed onboarding at timestamp `T1`
- **WHEN** the client replays `POST /api/v1/users/me:completeOnboarding` carrying valid `XSRF-TOKEN` / `X-XSRF-TOKEN` credentials with valid `profile` fields at a later time `T2`
- **THEN** `:server` applies the requested `profile` updates through a `@Primary` `tayt_user` RLS transaction without invoking `@AdminDatabase` or duplicating `tayt_admin.user_onboarding_completions`, and returns HTTP `200` whose `completeTime` remains `T1`

### Requirement: AIP-132 paginated ListPronounPresets and AIP-131 GetPronounPreset backed by bounded Caffeine caching
`GET /api/v1/pronounPresets` and `GET /api/v1/pronounPresets/{pronounPreset}` SHALL require an authenticated session, read curated `tayt_admin.pronoun_presets` rows through the `@Primary` `tayt_user` `SELECT` grant backed by a bounded `Caffeine` cache in `:server`, order collection results deterministically by `sort_order`, and support AIP-158 `pageSize` and `pageToken` pagination with `nextPageToken`.

#### Scenario: Authenticated client lists the eight seeded pronoun presets in deterministic order
- **GIVEN** an authenticated **User** holds an active session cookie and `V3` has seeded `tayt_admin.pronoun_presets`
- **WHEN** the client sends `GET /api/v1/pronounPresets`
- **THEN** `:server` responds with HTTP `200` and an OpenAPI-valid JSON payload containing `pronounPresets` with `displayName` values in exact order `["he/him", "she/her", "they/them", "she/they", "he/they", "xe/xem/xyr", "ask", "any"]`, each carrying `"name": "pronounPresets/<uuidv7>"`, and `"nextPageToken": ""`

#### Scenario: Paginated ListPronounPresets and single GetPronounPreset obey AIP-131, AIP-132, and AIP-158
- **GIVEN** an authenticated **User** holds an active session cookie
- **WHEN** the client requests `GET /api/v1/pronounPresets?pageSize=3`, follows the returned `nextPageToken` on a subsequent `GET /api/v1/pronounPresets?pageSize=3&pageToken=...`, requests `GET /api/v1/pronounPresets/<preset_uuidv7>`, and requests an unknown preset UUIDv7 or negative `pageSize`
- **THEN** the paginated requests return non-overlapping slices of size `3` followed by the remainder until `nextPageToken` is `""`, `GetPronounPreset` returns HTTP `200` with `{ "name": "pronounPresets/<preset_uuidv7>", "displayName": "..." }`, the unknown preset returns HTTP `404` `application/problem+json`, and the negative `pageSize` or malformed `pageToken` returns HTTP `400` `application/problem+json`

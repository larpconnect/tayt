---
status: "accepted"
date: 2026-12-29
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/business.md, glossary/technical.md), ADR-0006, ADR-0008, ADR-0009, ADR-0011, ADR-0013, ADR-0014, ADR-0015, ADR-0016, ADR-0017, and add-studio-magic-link-invites change
informed: All Tayt contributors and agents
---

# ADR-0018: Deliver Single-Use Studio Magic-Link Invites via Fragment-Preserved Bearer Tokens and Hashed `tayt_admin` Storage

## Context and Problem Statement

**Tayt** (**Skein**) established platform-wide **Instance Admin** bootstrap reconciliation, 3NF–5NF `tayt_user.studios` persistence with disjoint `[a-z]` non-UUID **Aliases**, and `ADMIN_ONLY` / `SELF_SERVE` **Studio** registration modes (`ADR-0017`). Adding curated `INVITE_ONLY` registration and single-use magic-link **Studio** invitations—which will also serve as a reusable capability-link pattern for future **Studio** staff and **Event** invite flows—raises four durable cross-cutting architectural questions:
1. How should a shareable magic link carry its high-entropy bearer secret into the SolidJS web **App** and preserve it across unauthenticated Google OIDC sign-in (`302 -> /`) and first-time **User** onboarding without leaking the raw token in HTTP request lines, HAProxy/Caddy access logs, `Referer` headers, or OAuth redirect parameters, and without weakening Caddy's read-only static `404`-on-unknown-path posture (`ADR-0008`)?
2. How should **Studio** invite records, optional recipient email restrictions, optional admin labels, and single-use redemption/revocation facts be modeled and schema-partitioned between `tayt_admin` and `tayt_user` (`ADR-0006`, `ADR-0009`, `ADR-0011`, `ADR-0014`)?
3. How should the HTTP/JSON `/api/v1` contract align with Google AIPs (`ADR-0013`) so bearer secrets never appear in resource names or URLs while still giving invited **Users** clear preflight feedback before filling out the **Create Studio** form?
4. How should invite-backed **Studio** creation interact with registration modes (`ADMIN_ONLY`, `INVITE_ONLY`, `SELF_SERVE`, and future `ADMIN_APPROVAL`), per-**User** ownership quotas (`max-owned-studios-per-user`), and `@AdminDatabase` concurrency bulkheads (`ADR-0006`, `ADR-0017`)?

## Decision Drivers

- Prevent capability bearer secrets from ever traversing HTTP request paths, query strings, proxy logs, `Referer` headers, or PostgreSQL plaintext columns, and preserve Caddy's strict static `file_server` (`404` on unknown paths) and `:server`'s fixed `302 -> /` OIDC post-login redirect (`ADR-0008`, `ADR-0015`).
- Maintain strict 3NF–5NF `NOT NULL` relational normalization (`ADR-0009`, `ADR-0014`), UUIDv7 entity identifiers (`ADR-0011`), and `tayt_admin` isolation (`ADR-0006`) so `tayt_user` never gains SQL visibility into invite digests, recipient email restrictions, or private admin labels.
- Conform strictly to Google **AIP-122** (non-secret resource names `studioInvites/{uuidv7}`), **AIP-133** (one-time secret returned only on `POST /api/v1/studioInvites`, and `Studio` creation remaining on `POST /api/v1/studios`), and **AIP-136** (`:revoke` and non-PII `:inspect` custom verbs).
- Guarantee single-use atomic redemption under concurrent requests without burning an invite when **Studio** **Alias** validation or uniqueness fails, and without starving `adminAuthBulkhead` on the 5-connection `@AdminDatabase` HikariCP pool.

## Considered Options

- **Option 1**: Format browser magic links as `<publicBaseUrl>/#invite=<256-bit Base64URL token>`, immediately capturing the token into tab-scoped `sessionStorage` and scrubbing the URL fragment via `history.replaceState`; store only 32-byte `SHA-256` digests and `1:0..1` `NOT NULL` projections (`studio_invite_email_restrictions`, `< 256`-char `studio_invite_labels`, `studio_invite_redemptions`, `studio_invite_revocations`) permanently inside `tayt_admin` with zero `tayt_user` grants and `ON DELETE RESTRICT` on actor/studio FKs (`ON DELETE CASCADE` only on `invite_id`); expose **Instance Admin** `POST/GET /api/v1/studioInvites` and `POST /api/v1/studioInvites/{studioInvite}:revoke` behind `tayt.studios.invites.max-concurrency: 1`, authenticated non-PII `POST /api/v1/studioInvites:inspect` behind `tayt.studios.invites.inspect.max-concurrency: 1`, and `POST /api/v1/studios` behind `tayt.studios.create.max-concurrency: 1` (enforced with `create + invites + invites.inspect < tayt.auth.admin.max-concurrency: 4`); and redeem `inviteToken` atomically on `POST /api/v1/studios` (`FOR NO KEY UPDATE` ordered `users` -> `studio_invites`) across all registration modes while bypassing `max-owned-studios-per-user` on that creation and counting naturally in `tayt_user.studio_admins` thereafter.
- **Option 2**: Route browser magic links through a dedicated SPA path (`/studio-invites/<raw_token>`) with Caddy `try_files` SPA fallback and a separate `POST /api/v1/studioInvites/{raw_token}:redeem` API endpoint.
- **Option 3**: Store all invite fields (nullable `restricted_email`, `label`, `redeemed_at`, `revoked_at`) in a single wide table granted `SELECT` to `tayt_user` under Row-Level Security and auto-prune expired invites via background cleanup.

## Decision Outcome

Chosen option: "**Option 1**", because RFC 3986 URL fragments keep raw bearer tokens completely off HTTP request lines and OAuth redirects while requiring zero Caddy or HAProxy routing changes, strict `tayt_admin` `SHA-256` + `1:0..1` normalization with `ON DELETE RESTRICT` actor/studio foreign keys protects invite metadata and preserves an uncorrupted audit trail, split sum-bounded bulkheads prevent `:inspect` traffic from starving **Instance Admin** management or auth headroom, and Google AIP `studioInvites` + `POST /api/v1/studios` `inviteToken` redemption cleanly composes across every registration mode without TOCTOU races or deadlocks.

- **Fragment-Based Browser Handoff & Tab-Scoped `sessionStorage` Continuity (`ADR-0008`, `ADR-0015`)**:
  - Shareable magic links use `<publicBaseUrl>/#invite=<raw_token>`, where `<raw_token>` is a 43-character unpadded Base64URL string generated from 32 `SecureRandom` bytes (`OpaqueTokenGenerator`).
  - On **App** boot, `:frontend` moves `<raw_token>` into tab-scoped `sessionStorage` and immediately strips `#invite=...` via `history.replaceState`, keeping the bearer token out of HTTP requests, reverse-proxy logs, `Referer` headers, and OIDC authorization parameters while surviving top-level Google OIDC redirects (`302 -> /`), `EMAIL_MISMATCH` account-switch logouts, and first-time **User** onboarding.
- **3NF–5NF `tayt_admin`-Isolated `studio_invites` Schema & Permanent Audit Retention (`ADR-0006`, `ADR-0009`, `ADR-0011`, `ADR-0014`)**:
  - `tayt_admin.studio_invites` uses an RFC 9562 UUIDv7 `id` primary key (`studioInvites/<uuidv7>`), `token_sha256 BYTEA NOT NULL UNIQUE` (`octet_length = 32`), `created_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT`, `created_at`, and `expires_at` (`expires_at = created_at + tayt.studios.registration.invite-ttl`, default `7d`), with `ENABLE` + `FORCE ROW LEVEL SECURITY` (`TO tayt, tayt_admin`) and zero `tayt_user` privileges.
  - Optional attributes and mutually exclusive terminal lifecycle events decompose into four `1:0..1` `NOT NULL` tables in `tayt_admin`: `studio_invite_email_restrictions` (normalized lowercase email), `studio_invite_labels` (`1..255` trimmed single-line chars, `< 256`, admin-only), `studio_invite_redemptions` (`studio_id UNIQUE REFERENCES tayt_user.studios (id) ON DELETE RESTRICT`, `redeemed_by_user_id REFERENCES tayt_user.users (id) ON DELETE RESTRICT`, `redeemed_at`), and `studio_invite_revocations` (`revoked_by_user_id REFERENCES tayt_user.users (id) ON DELETE RESTRICT`, `revoked_at`).
  - Only the four `invite_id REFERENCES tayt_admin.studio_invites (id)` child foreign keys use `ON DELETE CASCADE`; all four actor/studio references (`created_by_user_id`, `studio_id`, `redeemed_by_user_id`, `revoked_by_user_id`) enforce `ON DELETE RESTRICT` so deleting a **User** or **Studio** can never destroy audit history or silently remove a redemption/revocation row and resurrect a single-use invite. Invite rows are retained permanently for **Instance Admin** audit in `GET /api/v1/studioInvites` rather than deleted by background session cleanup.
- **Google AIP `/api/v1/studioInvites` Management, Non-PII `:inspect`, & Split Sum-Bounded Bulkheads (`ADR-0006`, `ADR-0013`)**:
  - **Instance Admins** mint (`POST /api/v1/studioInvites`, returning the raw `inviteToken` once in the `201 Created` body), list (`GET /api/v1/studioInvites` with `(created_at DESC, id DESC)` cursor pagination), and revoke (`POST /api/v1/studioInvites/{studioInvite}:revoke`, `409` if already redeemed) invites.
  - Authenticated **Users** preflight candidate tokens via `POST /api/v1/studioInvites:inspect` (`{ inviteToken }` in JSON body), receiving distinct non-PII statuses (`USABLE` + `expireTime`, `EMAIL_MISMATCH`, `EXPIRED`, `ALREADY_REDEEMED`, `REVOKED`, `INVALID_TOKEN`) without ever exposing `restrictedEmail`, `label`, creator, or redeemer details.
  - `@AdminDatabase` Studio endpoints are partitioned into three split, sum-bounded bulkheads—`tayt.studios.create.max-concurrency: 1` (`POST /api/v1/studios`), `tayt.studios.invites.max-concurrency: 1` (**Instance Admin** create/list/`:revoke`), and `tayt.studios.invites.inspect.max-concurrency: 1` (user-facing `:inspect`)—enforced at startup in `ConfigurationStartupGuard` as `create + invites + invites.inspect < tayt.auth.admin.max-concurrency` (`1 + 1 + 1 = 3 < 4` by default) so unprivileged `:inspect` bursts cannot starve **Instance Admin** management and auth traffic always retains `@AdminDatabase` pool headroom.
- **Atomic Cross-Mode, Quota-Exempt `POST /api/v1/studios` Redemption (`ADR-0017`)**:
  - `POST /api/v1/studios` accepts optional `inviteToken` (mutually exclusive with `ownerEmail`). When `inviteToken` is supplied by an onboarded **User**, `@AdminDatabase` locks `tayt_user.users` (`FOR NO KEY UPDATE`) followed by `tayt_admin.studio_invites` (`FOR NO KEY UPDATE`), verifies unrevoked/unredeemed/unexpired and optional verified-email match, authorizes creation across **any** registration mode (`ADMIN_ONLY`, `INVITE_ONLY`, `SELF_SERVE`, and future `ADMIN_APPROVAL`) while bypassing `max-owned-studios-per-user`, and atomically inserts `tayt_user.studios`, optional `studio_descriptions`, `studio_admins`, and `tayt_admin.studio_invite_redemptions` (rolling back cleanly on duplicate **Alias** conflicts without consuming the invite). The created `tayt_user.studio_admins` row counts naturally toward `ownedStudioCount` on subsequent uninvited `SELF_SERVE` checks.

### Consequences

- Good, because bearer invite secrets never appear in HTTP request paths, query strings, proxy access logs, `Referer` headers, OAuth redirect URLs, ECS application logs, or PostgreSQL plaintext columns.
- Good, because Caddy (`404` on unknown paths), HAProxy, and Spring Security's fixed `302 -> /` OIDC callback require zero structural modifications.
- Good, because locking `tayt_user.users` before `tayt_admin.studio_invites` (`FOR NO KEY UPDATE`) prevents AB-BA deadlocks, ensures a duplicate **Alias** conflict never burns a single-use invite, and `ON DELETE RESTRICT` on actor/studio FKs prevents deleting a **User** or **Studio** from wiping audit history or resurrecting a redeemed/revoked single-use invite.
- Bad, because `POST /api/v1/studioInvites:inspect` uses the `@AdminDatabase` pool rather than `@Primary` `tayt_user` (mitigated by isolating `:inspect` behind its own `tayt.studios.invites.inspect.max-concurrency: 1` bulkhead and enforcing `create + invites + invites.inspect < tayt.auth.admin.max-concurrency` (`1 + 1 + 1 = 3 < 4`) at startup, and triggered only when a client holds a pending `#invite=<token>` in `sessionStorage`).
- Bad, because URL fragments cannot render dynamic server-side OpenGraph link-preview metadata per invite (acceptable because capability magic links are private single-use credentials that MUST NOT be unfurled or prefetched by link-preview bots anyway—another security win of `#invite=<token>`, since chat unfurlers strip fragments and cannot accidentally trigger or log the token!).

### Confirmation

- `:migration` and `:integration` PostgreSQL tests verify `V6__add_studio_invites.sql` constraints (UUIDv7 `id`, 32-byte `token_sha256`, `< 256`-char `label`, `expires_at > created_at`, `ON DELETE RESTRICT` on `created_by_user_id`, `studio_id`, `redeemed_by_user_id`, and `revoked_by_user_id` with `ON DELETE CASCADE` solely on `invite_id`, and zero nullable/sequential columns) and `tayt_user` permission denial across all five `tayt_admin.studio_invite*` tables.
- `:common`, `:database`, `:api`, `:server`, and `:frontend` Layer 1 unit and slice tests verify `StudioInviteId`, OpenAPI `3.1` schema and route parity, `INVITE_ONLY` / `invite-ttl` / `create + invites + invites.inspect < tayt.auth.admin.max-concurrency` startup validation, non-PII `:inspect` responses, atomic single-use `FOR NO KEY UPDATE` redemption and rollback on duplicate **Alias**, token `toString()` redaction, and SolidJS `#invite=<token>` -> `sessionStorage` + URL scrubbing at `>= 85%` line and `>= 90%` branch coverage.
- `:integration` Cucumber + Testcontainers Compose + headless Chromium scenarios verify end-to-end signed-out `/#invite=<token>` -> Google OIDC sign-in -> **User** onboarding -> **Studio** creation, `INVITE_ONLY` enforcement, `restrictedEmail` mismatch, and `:revoke` behavior.

## Pros and Cons of the Options

### Option 1: `/#invite=<token>` fragment + `sessionStorage` + 3NF–5NF `tayt_admin` `SHA-256` tables + AIP `studioInvites` & `POST /api/v1/studios` `inviteToken`

- Good, because bearer tokens never cross HTTP URLs or link-preview bot unfurlers, `tayt_admin` completely hides invite hashes/emails/labels from `tayt_user`, `ON DELETE RESTRICT` safeguards audit integrity and single-use semantics, and `POST /api/v1/studios` remains the single resource creation path.
- Bad, because `:inspect` and admin invite management execute through split, sum-bounded `@AdminDatabase` bulkheads.

### Option 2: Path-based `/studio-invites/<raw_token>` with Caddy `try_files` SPA fallback and `POST /api/v1/studioInvites/{raw_token}:redeem`

- Good, because path URLs look conventional in browser address bars before scrubbing.
- Bad, because the raw bearer secret is transmitted in HTTP `GET` and `POST` request paths (exposing it to HAProxy/Caddy logs and chat link-preview bots), violates Google **AIP-122** resource naming, and breaks Caddy's `ADR-0008` `404`-on-unknown-path invariant.

### Option 3: Wide nullable `studio_invites` table exposed via `GRANT SELECT ... TO tayt_user` with background auto-pruning

- Good, because `:inspect` could run on `@Primary` `tayt_user`.
- Bad, because nullable lifecycle columns violate `ADR-0009`/`ADR-0014` 3NF–5NF rules, granting `tayt_user` `SELECT` on `studio_invites` risks exposing token digests or recipient email restrictions to userland SQL, and auto-pruning destroys **Instance Admin** invite audit history.

## More Information

- Related ADRs: `adr/0006-three-tier-postgresql-role-and-schema-isolation.md`, `adr/0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md`, `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md`, `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md`, `adr/0013-adopt-google-aip-resource-oriented-http-json-conventions-under-api-v1.md`, `adr/0014-expose-read-only-admin-tables-to-userland-and-decompose-optional-profile-facts.md`, `adr/0015-adopt-spring-security-filter-chain-spa-csrf-and-hashed-admin-storage-spis.md`, `adr/0016-standardize-layered-yaml-configtree-and-explicit-record-configuration-properties.md`, `adr/0017-partition-instance-admins-and-directory-readable-studios-with-non-uuid-aliases.md`
- Related change: `openspec/changes/add-studio-magic-link-invites/design.md`
- Related specs: `openspec/changes/add-studio-magic-link-invites/specs/studio-onboarding/spec.md`, `openspec/changes/add-studio-magic-link-invites/specs/database-migrations/spec.md`
- Revisit trigger: When per-invite custom TTL selection or automated outbound email delivery is introduced, or when **Studio**-level staff invitations reuse the fragment-preserved capability-token pattern.

---
status: "accepted"
date: 2026-12-30
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/business.md, glossary/technical.md), ADR-0006, ADR-0009, ADR-0011, ADR-0013, ADR-0014, ADR-0015, ADR-0016, ADR-0017, ADR-0018, and add-studio-approval-workflow change
informed: All Tayt contributors and agents
---

# ADR-0019: Govern Studio Approval Requests via a Cross-Table Alias Registry and Dual-Visibility 3NF–5NF Moderation Tables

## Context and Problem Statement

**Tayt** (**Skein**) established YAML-bootstrapped **Instance Admin** grants, directory-readable 3NF–5NF `tayt_user.studios` with disjoint `[a-z]` non-UUID **Aliases**, and `ADMIN_ONLY` / `SELF_SERVE` modes (`ADR-0017`), followed by `INVITE_ONLY` and single-use fragment-preserved magic-link invitations stored in `tayt_admin` (`ADR-0018`). Completing multi-mode **Studio** onboarding with the curated `ADMIN_APPROVAL` mode—where onboarded **Users** submit bounded **Studio** requests with an optional note to admins, reserve their requested **Alias** while `PENDING`, can `:cancel` their own `PENDING` request, and receive **Instance Admin** `:approve` or dual-reason `:reject` decisions—introduces four durable architectural questions:
1. How should a `PENDING` **Studio** request reserve its `[a-z]` non-UUID **Alias** immediately across *both* active `tayt_user.studios` and other `PENDING` requests (and release it cleanly on `:cancel` or `:reject`, or transfer it seamlessly to `tayt_user.studios` on `:approve`) without PostgreSQL `READ COMMITTED` phantom-read/write-skew races, without locking entire tables, and without allowing `tayt_user` SQL sessions to enumerate other **Users**' unapproved **Aliases**?
2. How should 3NF–5NF **Studio** request facts, requester-visible rejection reasons (`sharedReason`), admin-only private moderation notes (`privateReason`), and deciding-admin attribution be partitioned and RLS-protected inside `tayt_admin` (`ADR-0006`, `ADR-0009`, `ADR-0014`) so routine `GET /api/auth/session` and `GET /api/v1/studioRequests?mine=true` reads execute `100%` on `@Primary` `tayt_user` while PostgreSQL itself denies `tayt_user` access to `privateReason` and moderator identities?
3. How should submission anti-spam quotas (`max-open-requests-per-user` and `max-owned-studios-per-user`) compose with requester `:cancel`, **Instance Admin** `:approve`, and cross-mode magic-link invites (`ADR-0018`) under a deadlock-free row-locking discipline?
4. How should Google AIP `/api/v1/studioRequests` endpoints (`ADR-0013`) and `@AdminDatabase` concurrency bulkheads scale so adding request mutations and **Instance Admin** queue listing preserves dedicated sub-bulkhead isolation and guaranteed `/api/auth/*` headroom?

## Decision Drivers

- Guarantee race-free cross-table **Alias** uniqueness across `POST /api/v1/studios` (direct **Instance Admin**, `SELF_SERVE`, and `inviteToken` redemptions) and `POST /api/v1/studioRequests` under PostgreSQL `READ COMMITTED` concurrency, with zero gap during `:approve` handoff and full historical retention of `requested_alias` after `:reject` or `:cancel`.
- Enforce defense-in-depth data privacy in PostgreSQL (`ADR-0006`, `ADR-0009`, `ADR-0014`): keep `GET /api/auth/session` (`openRequestCount`, `canRequestStudio`) and `GET /api/v1/studioRequests?mine=true` (`sharedRejectionReason`) `100%` on the 10-connection `@Primary` `tayt_user` RLS pool while ensuring `tayt_user` has zero SQL table privileges on `privateReason`, moderator actor attribution, or other **Users**' pending **Aliases**.
- Maintain strict 3NF–5NF `NOT NULL` relational normalization with RFC 9562 UUIDv7 primary keys (`ADR-0011`) and `ON DELETE RESTRICT` on all actor and **Studio** audit foreign keys (`ADR-0018`) so deleting an account or **Studio** can never erase moderation history or resurrect a terminal request.
- Conform to Google **AIP-122**, **AIP-132**, **AIP-133**, and **AIP-136** under `/api/v1/studioRequests` (`Create`, cursor-paginated `List`, `:cancel`, `:approve`, `:reject`), prevent AB-BA row-lock deadlocks, and preserve sum-bounded `@AdminDatabase` sub-bulkhead isolation (`create + invites + invites.inspect + requests < tayt.auth.admin.max-concurrency < tayt.database.admin.max-pool-size`).

## Considered Options

- **Option 1**: Introduce a 1-column `tayt_admin.reserved_studio_aliases (alias TEXT PRIMARY KEY)` supertype registry (`tayt_admin`-only, zero `tayt_user` grants) referenced via `FOREIGN KEY (alias) ... ON DELETE RESTRICT` by both `tayt_user.studios` and `1:0..1` `tayt_admin.studio_request_open_aliases`; partition eleven 3NF–5NF `NOT NULL` `tayt_admin.studio_request*` tables into eight own-row `FOR SELECT TO tayt_user` forced-RLS tables (`studio_requests`, `descriptions`, `notes`, `open_aliases`, `approvals`, `rejections`, `shared_rejection_reasons`, `cancellations`) and three `tayt_admin`-only tables (`approval_actors`, `rejection_actors`, `private_rejection_reasons`) with `ON DELETE RESTRICT` on all actor/**Studio** audit FKs; enforce `openRequestCount < maxOpenRequestsPerUser` and `ownedStudioCount + openRequestCount < maxOwnedStudiosPerUser` at submission time (`FOR NO KEY UPDATE` on `tayt_user.users`) while keeping **Instance Admin** `:approve` unconditional (`FOR NO KEY UPDATE` on `tayt_admin.studio_requests`); and expose `/api/v1/studioRequests` with `mine=true` on `@Primary` `tayt_user` (`StudioReadBulkhead`) and mutations/admin-queue on `@AdminDatabase` (`StudioRequestBulkhead`, `tayt.studios.requests.max-concurrency: 1`) with default `tayt.database.admin.max-pool-size: 6` and `tayt.auth.admin.max-concurrency: 5`.
- **Option 2**: Check `NOT EXISTS` across `tayt_user.studios` and `tayt_admin.studio_requests` in application SQL without a shared supertype **Alias** table, store all request and nullable moderation columns (`shared_reason`, `private_reason`, `approved_by_user_id`, `rejected_by_user_id`) in a single `tayt_admin`-only `studio_requests` table, and route `GET /api/auth/session` `openRequestCount` lookups through `@AdminDatabase`.
- **Option 3**: Insert pending **Studio** requests directly into `tayt_user.studios` with a `status = 'PENDING' | 'ACTIVE' | 'REJECTED'` column and hide non-`ACTIVE` rows in application queries.

## Decision Outcome

Chosen option: "**Option 1**", because `tayt_admin.reserved_studio_aliases` lets PostgreSQL's unique primary-key index serialize cross-table **Alias** reservations atomically under `READ COMMITTED` without leaking pending **Aliases** to `tayt_user` or leaving an `:approve` race window, dual-tier 3NF–5NF `tayt_admin` tables keep routine `GET /api/auth/session` and `mine=true` reads `100%` on `@Primary` `tayt_user` RLS while physically denying `tayt_user` access to `privateReason` and moderator identities, `ON DELETE RESTRICT` preserves audit immutability, and single-resource locks on `:cancel` / `:approve` / `:reject` paired with scaled sum-bounded bulkheads (`4 < 5 < 6`) eliminate deadlocks and `@AdminDatabase` pool starvation.

- **Cross-Table `tayt_admin.reserved_studio_aliases` Supertype Registry (`ADR-0006`, `ADR-0017`)**:
  - `tayt_admin.reserved_studio_aliases (alias TEXT PRIMARY KEY)` enforces the `[a-z]`-leading non-UUID `3..63` kebab-case `CHECK` constraint with forced RLS (`FOR ALL TO tayt, tayt_admin`) and zero `tayt_user` privileges.
  - Both `tayt_user.studios (alias)` (backfilled in `V7`) and `tayt_admin.studio_request_open_aliases (alias UNIQUE)` reference `tayt_admin.reserved_studio_aliases (alias) ON DELETE RESTRICT`. Because PostgreSQL checks foreign keys as table owner `tayt` only during DML writes (which `tayt_user` never performs), `tayt_user` reads `tayt_user.studios` and own-row `studio_request_open_aliases` without needing `SELECT` on `reserved_studio_aliases`.
  - `POST /api/v1/studios` and `POST /api/v1/studioRequests` both claim `reserved_studio_aliases` first (`23505` -> HTTP `409 Conflict`); `:cancel` and `:reject` delete `studio_request_open_aliases` and `reserved_studio_aliases` (releasing the **Alias** while preserving `studio_requests.requested_alias`); `:approve` deletes `studio_request_open_aliases` and inserts `tayt_user.studios` while retaining `reserved_studio_aliases` intact across the handoff.
- **Dual-Visibility 3NF–5NF `tayt_admin.studio_request*` Schema & `ON DELETE RESTRICT` Audit Integrity (`ADR-0009`, `ADR-0011`, `ADR-0014`, `ADR-0018`)**:
  - Eight `NOT NULL` tables in `tayt_admin` receive opt-in `GRANT SELECT ... TO tayt_user` and non-recursive own-row `FOR SELECT TO tayt_user` forced RLS (`requested_by_user_id = current_user_id` on `studio_requests` and parent-`EXISTS` on `1:0..1` child tables): `studio_requests` (UUIDv7 `id`), `studio_request_descriptions` (`<= 2000` chars), `studio_request_notes` (`<= 1000` chars), `studio_request_open_aliases`, `studio_request_approvals`, `studio_request_rejections`, `studio_request_shared_rejection_reasons` (`<= 500` chars), and `studio_request_cancellations`.
  - Three `NOT NULL` moderation tables in `tayt_admin` carry **zero** `tayt_user` privileges (`FOR ALL TO tayt, tayt_admin` only): `studio_request_approval_actors`, `studio_request_rejection_actors`, and `studio_request_private_rejection_reasons` (`<= 1000` chars).
  - All four actor and **Studio** audit foreign keys (`requested_by_user_id`, `studio_id`, `approved_by_user_id`, `rejected_by_user_id`) enforce `ON DELETE RESTRICT`; only intra-request `request_id` child FKs use `ON DELETE CASCADE`.
- **Submission Quotas, Unconditional `:approve`, & Deadlock-Free Row Locking (`ADR-0017`, `ADR-0018`)**:
  - `POST /api/v1/studioRequests` requires `mode == ADMIN_APPROVAL` and an onboarded non-**Instance Admin** caller, locks `tayt_user.users` `FOR NO KEY UPDATE`, and enforces both `openRequestCount < maxOpenRequestsPerUser` (default `1`) and `ownedStudioCount + openRequestCount < maxOwnedStudiosPerUser` (`409` when either cap is reached). Valid single-use magic-link `inviteToken` redemptions on `POST /api/v1/studios` continue to work in `ADMIN_APPROVAL` mode (`ADR-0018`), subject to `reserved_studio_aliases` uniqueness.
  - `:cancel` (by the requesting **User**), `:approve` (**Instance Admin**, unconditional regardless of subsequent `ownedStudioCount`), and `:reject` (**Instance Admin**, optional `sharedReason` and optional `privateReason`) lock `tayt_admin.studio_requests` `FOR NO KEY UPDATE` without locking `tayt_user.users`, preventing AB-BA deadlocks and working cleanly across any subsequent `registration.mode` transition.
- **Google AIP `/api/v1/studioRequests` Dual-Pool Routing & Sum-Bounded Bulkheads (`ADR-0006`, `ADR-0013`, `ADR-0016`)**:
  - `GET /api/auth/session` (`maxOpenRequestsPerUser`, `openRequestCount`, `canRequestStudio`) and `GET /api/v1/studioRequests?mine=true` execute `100%` on `@Primary` `tayt_user` RLS (`StudioReadBulkhead`), projecting requester-safe fields only.
  - `POST /api/v1/studioRequests`, `GET /api/v1/studioRequests` (`mine=false`, **Instance Admin** queue), `:cancel`, `:approve`, and `:reject` execute on `@AdminDatabase` behind `StudioRequestBulkhead` (`tayt.studios.requests.max-concurrency: 1`). Default `tayt.database.admin.max-pool-size` increases from `5` to `6` and `tayt.auth.admin.max-concurrency` increases from `4` to `5`, with `ConfigurationStartupGuard` enforcing `create + invites + invites.inspect + requests < tayt.auth.admin.max-concurrency < tayt.database.admin.max-pool-size` (`4 < 5 < 6`).

### Consequences

- Good, because PostgreSQL enforces cross-table **Alias** uniqueness across active **Studios** and `PENDING` requests declaratively and race-free under `READ COMMITTED`, with zero gap during `:approve` and immediate release on `:cancel` or `:reject`.
- Good, because `GET /api/auth/session` and `GET /api/v1/studioRequests?mine=true` consume zero `@AdminDatabase` connections, while PostgreSQL table ACLs physically block `tayt_user` from reading `private_reason`, deciding-admin identities, or global `reserved_studio_aliases`.
- Good, because `ON DELETE RESTRICT` on all actor/**Studio** foreign keys prevents account or **Studio** deletion from corrupting moderation history or resurrecting terminal requests, and disjoint row-lock scopes eliminate AB-BA deadlocks.
- Bad, because decomposing dual-visibility optional attributes and terminal outcomes in 3NF–5NF introduces twelve focused tables in `V7__add_studio_requests.sql` (mitigated by clean `LEFT JOIN` repository projections encapsulated inside `StudioRequestRepository` and comprehensive PostgreSQL schema/RLS tests).
- Bad, because default `@AdminDatabase` HikariCP `max-pool-size` increases by `+1` connection (`5 -> 6`) to accommodate the dedicated 1-slot `tayt.studios.requests.max-concurrency` bulkhead alongside `create`, `invites`, `invites.inspect`, and reserved `/api/auth/*` headroom (negligible resource overhead on PostgreSQL 19).

### Confirmation

- `:migration` and `:integration` Testcontainers PostgreSQL suites verify `V7__add_studio_requests.sql` constraints (UUIDv7 `id`, `[a-z]` non-UUID `reserved_studio_aliases` and `studios_alias_reserved_fk`, character-length and normalized-newline checks on `description`, `request_note`, `shared_reason`, and `private_reason`, `ON DELETE RESTRICT` on actor/**Studio** FKs, and zero nullable/sequential columns), own-row `tayt_user` RLS on the eight requester-readable tables, and `42501 permission denied` for `tayt_user` on `reserved_studio_aliases`, `studio_request_approval_actors`, `studio_request_rejection_actors`, and `studio_request_private_rejection_reasons`.
- `:common`, `:database`, `:api`, `:server`, and `:frontend` Layer 1 unit/slice suites verify `StudioRequestId`, OpenAPI `3.1` schema and `22`-route parity, `ADMIN_APPROVAL` and `4 < 5 < 6` bulkhead startup guards, cross-table **Alias** `409` conflicts and release, submission caps vs. unconditional `:approve`, filter-bound `pageToken` cursors, strict hiding of `privateRejectionReason` and `decidedBy*` on requester responses, and SolidJS requester/admin UI flows at `>= 85%` line and `>= 90%` branch coverage.
- `:integration` Cucumber HTTP wire-validation and headless Chromium Compose suites verify end-to-end `ADMIN_APPROVAL` request submission, cross-table **Alias** reservation, requester `:cancel`, **Instance Admin** `:approve`, and dual-reason `:reject` (confirming the requester sees `sharedReason` and never sees `privateReason` or moderator email).

## Pros and Cons of the Options

### Option 1: Cross-table `tayt_admin.reserved_studio_aliases` + dual-visibility 3NF–5NF `tayt_admin.studio_request*` tables + sum-bounded `StudioRequestBulkhead`

- Good, because cross-table **Alias** reservation is serialized atomically by a single primary-key B-tree without exposing pending **Aliases** to `tayt_user`, userland session/`mine=true` reads stay `100%` on `@Primary` `tayt_user`, and PostgreSQL table privileges physically isolate `private_reason` and deciding-admin attribution.
- Bad, because `V7` defines twelve normalized tables and bumps default `@AdminDatabase` `max-pool-size` from `5` to `6`.

### Option 2: Application-level `NOT EXISTS` checks across separate tables + single wide `tayt_admin`-only `studio_requests` table

- Good, because fewer SQL tables are created in `V7`.
- Bad, because cross-table `NOT EXISTS` checks suffer from phantom-read/write-skew races under `READ COMMITTED`, nullable moderation columns violate `ADR-0009`/`ADR-0014` 3NF–5NF rules, and keeping the entire table `tayt_admin`-only forces every `GET /api/auth/session` call onto `@AdminDatabase`.

### Option 3: Store `PENDING` and `REJECTED` requests as draft rows inside `tayt_user.studios`

- Good, because `studios.alias UNIQUE` would naturally block duplicate **Aliases** while `PENDING`.
- Bad, because `tayt_user.studios` is directory-readable to all authenticated **Users** (`ADR-0017`), prematurely mints UUIDv4 `public_id`s for unapproved troupes, prevents multiple historical rejected/cancelled requests from proposing the same **Alias** without deleting audit history, and pollutes every **Studio** directory query with draft-filtering predicates.

## More Information

- Related ADRs: `adr/0006-three-tier-postgresql-role-and-schema-isolation.md`, `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md`, `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md`, `adr/0013-adopt-google-aip-resource-oriented-http-json-conventions-under-api-v1.md`, `adr/0014-expose-read-only-admin-tables-to-userland-and-decompose-optional-profile-facts.md`, `adr/0015-adopt-spring-security-filter-chain-spa-csrf-and-hashed-admin-storage-spis.md`, `adr/0016-standardize-layered-yaml-configtree-and-explicit-record-configuration-properties.md`, `adr/0017-partition-instance-admins-and-directory-readable-studios-with-non-uuid-aliases.md`, `adr/0018-deliver-studio-magic-link-invites-via-fragment-tokens-and-hashed-admin-storage.md`
- Related change: `openspec/changes/add-studio-approval-workflow/design.md`
- Related specs: `openspec/changes/add-studio-approval-workflow/specs/studio-onboarding/spec.md`, `openspec/changes/add-studio-approval-workflow/specs/database-migrations/spec.md`
- Revisit trigger: When **Studio** archival, **Alias** renaming/redirects, or outbound moderation email notifications are introduced.

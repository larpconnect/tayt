---
status: "accepted"
date: 2026-12-25
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/business.md, glossary/technical.md), ADR-0004, ADR-0009, and add-google-oidc-login change
informed: All Tayt contributors and agents
---

# ADR-0011: Standardize on Non-Sequential UUIDv7 Entity Keys with Dedicated UUIDv4 Public Identifiers for Users and Studios

## Context and Problem Statement

As **Tayt** (**Skein**) introduces its first persistent entities (`tayt_user.users` and supporting authentication tables, followed later by **Studios**, **Events**, and **Moments**), it must establish a consistent repository-wide identifier policy across PostgreSQL 19 schemas, Java domain types, and OpenAPI `3.1` contracts.

Sequential integer identifiers (`SERIAL`, `BIGSERIAL`, `GENERATED ... AS IDENTITY`) leak platform growth rates, account and **Studio** counts, and trivial enumeration vectors while complicating offline PWA creation and future federation (`DESIGN.md`). Conversely, RFC 9562 **UUIDv7** offers monotonic millisecond-prefixed B-tree index locality ideal for PostgreSQL primary and foreign keys, yet embeds a 48-bit creation timestamp—which for privacy-sensitive **User** and **Studio** identifiers would allow external observers to infer the exact moment an **Individual** registered an account or founded a **Studio**.

How should **Tayt** generate, store, type, and expose entity identifiers across internal database tables and external API surfaces?

## Decision Drivers

- Eliminate sequential integer identifiers across the entire platform to prevent enumeration, growth-rate disclosure, and distributed/offline ID coordination bottlenecks.
- Maximize PostgreSQL B-tree primary-key and foreign-key locality using time-ordered RFC 9562 **UUIDv7** wherever creation-time inference is either strictly internal or benign.
- Prevent external callers from inferring account or organization creation timestamps from **User** or **Studio** identifiers shared outside the system.
- Enforce version invariants both at compile time in Java 25 and at write time in PostgreSQL 19 DDL so internal **UUIDv7** **User**/**Studio** keys are never accidentally serialized as external IDs.

## Considered Options

- Forbid sequential identifiers repository-wide; use RFC 9562 **UUIDv7** for all internal primary/foreign keys and for external entity IDs where creation-date inference is acceptable, and pair `users` (and future `studios`) with a dedicated `public_id UUID UNIQUE NOT NULL` (**UUIDv4**) exposed exclusively in external APIs, enforced by PostgreSQL `uuid_extract_version` `CHECK` constraints and distinct Java 25 `record` wrapper types.
- Use a single **UUIDv4** `id` primary key on `users` and `studios` (with **UUIDv7** on all other tables) without a separate internal **UUIDv7** primary key.
- Use **UUIDv7** uniformly as both the internal primary key and external public identifier for every entity, including **Users** and **Studios**.
- Use database-generated sequential `BIGINT` (`IDENTITY`) primary keys internally paired with external **UUIDv4** `public_id` columns.

## Decision Outcome

Chosen option: "Forbid sequential identifiers repository-wide; use RFC 9562 **UUIDv7** for all internal primary/foreign keys and for external entity IDs where creation-date inference is acceptable, and pair `users` (and future `studios`) with a dedicated `public_id UUID UNIQUE NOT NULL` (**UUIDv4**) exposed exclusively in external APIs, enforced by PostgreSQL `uuid_extract_version` `CHECK` constraints and distinct Java 25 `record` wrapper types", because it preserves B-tree locality across every internal table and foreign-key join (`users.id`, `studios.id`, `tayt.current_user_id` RLS) while guaranteeing zero timestamp leakage on externally visible **User** and **Studio** IDs and zero sequential integers anywhere in **Tayt**.

- **No Sequential IDs**: Application tables MUST NOT declare `SERIAL`, `BIGSERIAL`, `SMALLSERIAL`, or `GENERATED ... AS IDENTITY` columns (using natural cryptographic digest primary keys such as `BYTEA` `SHA-256` hashes only for opaque ephemeral tokens like `oauth_authorization_requests.state_hash` and `user_sessions.token_hash`).
- **Default UUIDv7 Everywhere**: Every internal primary key (`users.id`, `user_emails.id`, `oauth_providers.id`, `oauth_identities.id`, future `studios.id`, etc.) and every external entity ID whose creation timestamp is not privacy-sensitive uses RFC 9562 **UUIDv7**, validated in PostgreSQL 19 via `CHECK (uuid_extract_version(id) = 7)`.
- **Dedicated UUIDv4 `public_id` on Users and Studios**: `tayt_user.users` (and future `studios`) declares `public_id UUID NOT NULL UNIQUE` constrained by `CHECK (uuid_extract_version(public_id) = 4)`. All OpenAPI `3.1` responses and URLs referencing a **User** or **Studio** expose `public_id` (serialized as `id` in public DTOs) and never expose the internal **UUIDv7** `id`.
- **Compile-Time Java Value Types**: `:common` defines distinct `@NullMarked` Java 25 `record` identifier types (e.g., internal `UserId` requiring `uuid.version() == 7` vs. external `PublicUserId` requiring `uuid.version() == 4`) so `:api` DTOs cannot compile if passed an internal **UUIDv7** `UserId`.

### Consequences

- Good, because all internal PostgreSQL B-tree primary keys, foreign-key indexes, and RLS predicates operate over sequential-friendly **UUIDv7** values while external **User** and **Studio** IDs remain completely opaque **UUIDv4** random identifiers.
- Good, because avoiding sequential integers prepares **Tayt** cleanly for offline client ID generation and future 2.x/3.x federation (`DESIGN.md`).
- Bad, because `users` and future `studios` store and index two `UUID` columns (`id` PK and `public_id` `UNIQUE`) and require translating external **UUIDv4** `public_id` path/body parameters to internal **UUIDv7** `id` keys at repository boundaries.

### Confirmation

- Flyway migrations (`V2__create_identity_and_oauth_tables.sql` onward) enforce `CHECK (uuid_extract_version(...) = 7)` on entity `id` columns and `CHECK (uuid_extract_version(public_id) = 4)` on `users.public_id`, with zero sequence-backed columns.
- Unit tests in `:common`, `:database`, and `:api` verify UUID version rejections on `UserId` (`v7`) vs. `PublicUserId` (`v4`).
- Cucumber scenarios in `:integration` verify that `GET /api/auth/session` emits a version-`4` UUID for `user.id` while `tayt_user.users.id` stores a version-`7` UUID.

## Pros and Cons of the Options

### Dual UUIDs (`id` UUIDv7 internal PK + `public_id` UUIDv4 external) for Users/Studios; UUIDv7 everywhere else; zero sequential IDs

Use **UUIDv7** for all internal PKs/FKs and non-sensitive external IDs, add **UUIDv4** `public_id` only on `users` and `studios`, and forbid sequential IDs.

- Good, because internal joins and B-tree page splits remain time-ordered across 100% of tables, including high-fan-in foreign keys referencing `users(id)` and `studios(id)`.
- Good, because external callers learn zero timestamp or sequence metadata about **Users** or **Studios**.
- Bad, because developers must keep internal `UserId` (`v7`) and external `PublicUserId` (`v4`) distinct—mitigated via separate Java `record` types and PostgreSQL `uuid_extract_version` checks.

### Single UUIDv4 primary key on `users` and `studios`; UUIDv7 elsewhere

Store only a single **UUIDv4** `id` on `users` and `studios`.

- Good, because `users` and `studios` carry one `UUID` column instead of two.
- Bad, because random **UUIDv4** primary keys sacrifice B-tree insertion locality on `users`, `studios`, and composite indexes leading with `user_id` or `studio_id` as active user and studio counts grow.

### Uniform UUIDv7 for all internal and external IDs

Expose **UUIDv7** directly in public APIs for **Users** and **Studios**.

- Good, because every entity uses a single UUID version everywhere.
- Bad, because any external party seeing a **User** or **Studio** UUID can trivially decode its top 48 bits into the exact UTC millisecond of creation.

### Internal `BIGINT IDENTITY` primary keys + external UUID columns

Use sequential 64-bit integers internally and UUIDs externally.

- Good, because `BIGINT` keys occupy 8 bytes instead of 16 bytes.
- Bad, because database sequences centralize ID allocation (clashing with offline-first PWA workflows and federation goals) and violate the architectural constraint against sequential identifiers.

## More Information

- Related ADRs: `adr/0004-spec-first-openapi-with-dual-drift-guards.md`, `adr/0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md`
- Related change: `openspec/changes/add-google-oidc-login/design.md`
- Related specs: `openspec/changes/add-google-oidc-login/specs/database-migrations/spec.md`, `openspec/changes/add-google-oidc-login/specs/user-authentication/spec.md`
- Revisit trigger: When new privacy-sensitive top-level entities beyond **User** and **Studio** require opting into the **UUIDv4** `public_id` pattern alongside **UUIDv7** internal keys.

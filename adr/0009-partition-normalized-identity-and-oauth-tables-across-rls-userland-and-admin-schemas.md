---
status: "accepted"
date: 2026-12-25
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/business.md, glossary/technical.md), ADR-0005, ADR-0006, and add-google-oidc-login change
informed: All Tayt contributors and agents
---

# ADR-0009: Partition 3NF–5NF User Identity and OIDC Authentication Tables Across RLS-Enforced `tayt_user` and Schema-Isolated `tayt_admin`

## Context and Problem Statement

**Tayt** (**Skein**) models a **User** as an **Individual** who holds an account and can authenticate, distinct from walk-in **Participants** who may appear on future **Studio** rosters without logins. Introducing the platform's first authentication tables requires resolving two intertwined relational and security boundaries on top of `ADR-0006`'s three-tier PostgreSQL setup (`tayt` DDL owner, `tayt_admin` administration role, and `tayt_user` userland role—all `NOBYPASSRLS`):

1. Denormalized account schemas (`users` carrying provider columns, mutable emails, nullable verification timestamps, or boolean `is_primary` flags) violate 3NF–5NF as soon as a **User** changes their upstream provider email, adds a second email, or links another login method.
2. Placing OIDC handshake secrets, upstream `(issuer, subject)` bindings, and session hashes in `tayt_user` exposes authentication mechanics to ordinary userland queries, while placing **User**, **Profile**, and email tables in `tayt_admin` forces everyday **Individual** reads off the `@Primary` `tayt_user` pool and delays proving PostgreSQL Row-Level Security (RLS).

How should **Tayt** normalize and partition **User** identity, email, **Profile**, OIDC federation, and session tables across PostgreSQL schemas and runtime transaction pools?

## Decision Drivers

- Maintain strict 3NF–5NF relational integrity with `NOT NULL` fact projections, immutable OIDC `(provider_id, subject)` bindings, and pure foreign-key enforcement of primary email ownership.
- Avoid creating a cross-tenant global `individuals` shadow directory for unauthenticated people; anchor global accounts solely in `users`.
- Physically isolate OIDC handshake verifiers, nonces, upstream subject bindings, and session token hashes inside `tayt_admin` where the `@Primary` `tayt_user` role has zero table privileges.
- Enforce `ENABLE` and `FORCE ROW LEVEL SECURITY` on `tayt_user` identity tables via transaction-local `tayt.current_user_id` without breaking `@AdminDatabase` first-login **User** registration or `tayt`-owned cross-schema foreign-key checks under `NOBYPASSRLS`.

## Considered Options

- Nine `NOT NULL` 3NF–5NF tables split across `tayt_user` (`users`, `user_profiles`, `user_emails`, `user_email_verifications`, `user_primary_emails` with composite ownership FK, governed by `ENABLE` + `FORCE ROW LEVEL SECURITY` with `TO tayt, tayt_admin` permissive and `TO tayt_user` self-scoped via transaction-local `set_config('tayt.current_user_id', ..., true)`) and `tayt_admin` (`oauth_providers`, `oauth_identities`, `oauth_authorization_requests`, `user_sessions`), backed by separate `@AdminDatabase` and `@Primary` `TransactionTemplate` runners using explicitly schema-qualified SQL.
- Place all account, email, OIDC, and session tables inside `tayt_admin` (granting `SELECT` on `tayt_admin.users` to `tayt_user`) and keep only `user_profiles` in `tayt_user`.
- Introduce a global `individuals` supertype table above `users` or consolidate `users`, emails, **Profile**, and OIDC columns into a denormalized single-schema `users` table.

## Decision Outcome

Chosen option: "Nine `NOT NULL` 3NF–5NF tables split across `tayt_user` (`users`, `user_profiles`, `user_emails`, `user_email_verifications`, `user_primary_emails` with composite ownership FK, governed by `ENABLE` + `FORCE ROW LEVEL SECURITY` with `TO tayt, tayt_admin` permissive and `TO tayt_user` self-scoped via transaction-local `set_config('tayt.current_user_id', ..., true)`) and `tayt_admin` (`oauth_providers`, `oauth_identities`, `oauth_authorization_requests`, `user_sessions`), backed by separate `@AdminDatabase` and `@Primary` `TransactionTemplate` runners using explicitly schema-qualified SQL", because it eliminates multi-valued and boolean-flag anomalies in pure relational DDL, hides authentication and session state from `tayt_user` at the schema-ACL layer, and exercises transaction-local RLS on `@Primary` userland reads from the first domain table forward.

- **Userland 3NF–5NF Identity Cluster (`tayt_user`)**:
  - `tayt_user.users (id, public_id, created_at)` serves as the sole global account anchor with internal **UUIDv7** `id` PK, external **UUIDv4** `public_id` `UNIQUE` (per `ADR-0011`), and zero provider or mutable columns.
  - `tayt_user.user_profiles (user_id, display_name, updated_at)` stores portable **Profile** attributes (`1:0..1`).
  - `tayt_user.user_emails (id, user_id, email, created_at)` (`UNIQUE (email)`, `UNIQUE (user_id, id)`), `tayt_user.user_email_verifications (user_email_id, verified_at)`, and `tayt_user.user_primary_emails (user_id, user_email_id)` (`FOREIGN KEY (user_id, user_email_id) REFERENCES tayt_user.user_emails (user_id, id)`) decompose email ownership, verification, and primary selection without nullable status timestamps or mutable `is_primary` flags.
- **Admin Authentication & Session Cluster (`tayt_admin`)**:
  - `tayt_admin.oauth_providers`, `tayt_admin.oauth_identities` (`UNIQUE (provider_id, subject)` referencing `tayt_user.users(id)`), `tayt_admin.oauth_authorization_requests` (keyed by `state_hash` and storing `browser_binding_hash BYTEA NOT NULL CHECK (octet_length(browser_binding_hash) = 32)`, the SHA-256 digest of the `HttpOnly; SameSite=Lax; Path=/api/auth/callback/google` `tayt_oauth_state` correlation cookie for Login CSRF defense), and `tayt_admin.user_sessions` (keyed by `token_hash` referencing `tayt_user.users(id)`) reside exclusively in `tayt_admin` with zero grants to `tayt_user`.
- **Forced RLS, Defense-in-Depth Table Revokes & Dual Transaction Runners**:
  - Every `tayt_user` identity table enables `ENABLE ROW LEVEL SECURITY` and `FORCE ROW LEVEL SECURITY` with `FOR ALL TO tayt, tayt_admin USING (true) WITH CHECK (true)` (allowing `tayt_admin` first-login provisioning and `tayt`-owned cross-schema FK triggers despite `NOBYPASSRLS`) and restrictive `TO tayt_user` policies matching `nullif(current_setting('tayt.current_user_id', true), '')::uuid` against internal `users.id` / `user_id`.
  - To prevent `tayt_user` from mutating an email address in place without clearing verification, `tayt_user.users`, `tayt_user.user_emails`, and `tayt_user.user_email_verifications` enforce `FOR SELECT`-only RLS policies for `tayt_user` paired with explicit defense-in-depth `REVOKE INSERT, UPDATE, DELETE ON tayt_user.users, tayt_user.user_emails, tayt_user.user_email_verifications FROM tayt_user` (while `user_profiles` and `user_primary_emails` remain writable for the authenticated **User**'s own rows via RLS, and `tayt_admin` retains full DML across both schemas).
  - `DatabaseModuleConfiguration` wires distinct `@AdminDatabase` (`adminDataSource`) and `@Primary` (`userDataSource`, executing `set_config('tayt.current_user_id', ?, true)`) `TransactionTemplate` runners, and all SQL explicitly qualifies `tayt_admin.*` and `tayt_user.*`.

### Consequences

- Good, because upstream OIDC email changes, future secondary OAuth providers, and future passwordless/magic-link flows require zero structural alterations to `tayt_user.users` or `tayt_admin.oauth_identities`.
- Good, because `tayt_user` connections receive `permission denied` on `tayt_admin.*`, cannot mutate `users`, `user_emails`, or `user_email_verifications`, and fail closed to zero rows on `tayt_user.*` whenever `tayt.current_user_id` is unset, while `set_config(..., true)` guarantees zero cross-request leakage on pooled HikariCP connections.
- Bad, because first-login registration spans seven inserts across two schemas inside an `@AdminDatabase` transaction, requiring explicit schema qualification everywhere due to `tayt_admin`'s `tayt_admin, public` `search_path`.
- Bad, because every future `tayt_user` table referenced by cross-schema foreign keys under `FORCE ROW LEVEL SECURITY` must remember to include `tayt` (and `tayt_admin` where administratively written) in a permissive RLS policy.

### Confirmation

- `V2__create_identity_and_oauth_tables.sql` in `:migration` declaratively creates the nine tables (including `browser_binding_hash` on `tayt_admin.oauth_authorization_requests`), composite FKs, provider seed, `ENABLE` / `FORCE ROW LEVEL SECURITY` policies (`FOR SELECT`-only for `tayt_user` on `users`, `user_emails`, and `user_email_verifications`), and explicit `REVOKE INSERT, UPDATE, DELETE ... FROM tayt_user` statements.
- Unit tests in `:database` verify atomic `@AdminDatabase` commit/rollback and `@Primary` transaction-local `set_config(..., true)` scoping.
- Cucumber + Testcontainers PostgreSQL 19 scenarios in `:integration` verify first-login 3NF–5NF persistence, `tayt_user` denial on `tayt_admin.*` and DML denial on `users`/`user_emails`/`user_email_verifications`, zero-row fail-closed queries without `tayt.current_user_id`, and strict per-**User** RLS row filtering.

## Pros and Cons of the Options

### Split 3NF–5NF tables across `tayt_user` (forced RLS) and `tayt_admin` (schema-isolated auth) with dual transaction runners

Keep account, **Profile**, and normalized email tables in `tayt_user` under forced RLS and keep OIDC provider, subject binding, handshake, and session tables in `tayt_admin`.

- Good, because it aligns directly with `ADR-0006`'s division between server/auth administration (`tayt_admin`) and **Individual**/**Studio** userland (`tayt_user`).
- Good, because composite foreign keys and fact tables enforce 3NF–5NF invariants directly in PostgreSQL without application-only checks.
- Bad, because queries and migrations must consistently schema-qualify `tayt_admin.*` and `tayt_user.*` and declare `TO tayt, tayt_admin` RLS policies alongside `TO tayt_user` policies.

### Place all `users`, `user_emails*`, `oauth_*`, and `user_sessions` tables in `tayt_admin`

Keep only `user_profiles` in `tayt_user` and grant `SELECT ON tayt_admin.users TO tayt_user`.

- Good, because `tayt_user` lacks even table-level `SELECT` privilege on `user_emails` regardless of RLS configuration.
- Bad, because ordinary **Individual** account and email reads/updates are forced onto the `@AdminDatabase` pool instead of `@Primary` `tayt_user`.

### Global `individuals` supertype or denormalized single-table `users`

Either model unauthenticated people in a global `individuals` table above `users` or store OIDC subject, email, verification, and display name columns directly on `users`.

- Good, because a single denormalized `users` table reduces initial `JOIN` and `INSERT` count.
- Bad, because a global unauthenticated `individuals` directory leaks or collides across multi-tenant **Studios**, while denormalized `users` columns violate 3NF–5NF and break multi-provider or multi-email evolution.

## More Information

- Related ADRs: `adr/0005-standalone-spring-free-flyway-migration-cli.md`, `adr/0006-three-tier-postgresql-role-and-schema-isolation.md`, `adr/0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md`
- Related change: `openspec/changes/add-google-oidc-login/design.md`
- Related specs: `openspec/changes/add-google-oidc-login/specs/database-migrations/spec.md`, `openspec/changes/add-google-oidc-login/specs/database-infrastructure/spec.md`
- Revisit trigger: When **Studio** multi-tenant membership tables introduce composite `(current_user_id, current_studio_id)` RLS session variables on `UserRlsTransactionRunner`, or when **Participant** roster claiming links **Studio**-scoped walk-in records to `tayt_user.users`.

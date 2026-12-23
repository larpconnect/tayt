---
status: "accepted"
date: 2026-12-23
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md, glossary/business.md, glossary/technical.md), ADR-0003, ADR-0005, and add-flyway-and-database-roles change
informed: All Tayt contributors and agents
---

# ADR-0006: Enforce Three-Tier PostgreSQL Non-Superuser Role and Schema Isolation with Dual Runtime Pools

## Context and Problem Statement

**Tayt** is a multi-tenant platform serving both **Studio** organizations and **Individual** participants alongside platform-wide server administration. Running schema migrations, administrative operations, and **Studio** / **Individual** userland requests under a single PostgreSQL role or schema creates an overly broad blast radius: any runtime SQL bug or injection could execute destructive DDL (`DROP`/`ALTER`), read Flyway migration metadata or internal platform tables, or cross privilege boundaries between userland and server administration before Row-Level Security even evaluates.

How should PostgreSQL roles, schemas, cross-schema permissions, and runtime `:database` connection pools be partitioned across **Tayt**?

## Decision Drivers

- Separate cluster superuser (`postgres`), DDL/migration execution (`tayt`), server administration (`tayt_admin`), and **Studio** / **Individual** userland operations (`tayt_user`) into distinct PostgreSQL roles with distinct fail-closed credentials.
- Guarantee zero runtime DDL capability (`CREATE`, `ALTER`, `DROP`) for both `tayt_admin` and `tayt_user`, and keep all three application roles `NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS`.
- Allow `tayt_admin` default DML across both `tayt_admin` and `tayt_user` schemas while restricting cross-tier reads (`tayt_admin` into `tayt`, and `tayt_user` into `tayt` and `tayt_admin`) to explicit per-table grants.
- Expose both runtime privilege tiers (`@Primary` `tayt_user` and `@AdminDatabase` `tayt_admin`) cleanly through `:database`'s `DatabaseModuleConfiguration` with unified readiness health probing.

## Considered Options

- Three `NOSUPERUSER` `LOGIN` roles (`tayt`, `tayt_admin`, `tayt_user`) provisioned at the cluster/infrastructure layer with distinct fail-closed passwords; three schemas (`tayt`, `tayt_admin`, `tayt_user`) all owned by `tayt` in Flyway `V1` with `USAGE`-only opt-in cross-schema visibility (`tayt_admin` granted default DML on `tayt_admin` and `tayt_user`; `tayt_user` granted default DML on `tayt_user`); and dual lazy Hikari pools (`@Primary` `tayt_user` + `@AdminDatabase` `tayt_admin`) in `:database` both probed via `SELECT 1`.
- Three roles where each role is the PostgreSQL `AUTHORIZATION` owner of its own schema (`tayt_admin` owns `SCHEMA tayt_admin`, `tayt_user` owns `SCHEMA tayt_user`), with `tayt` granted role membership to run migrations.
- Single shared runtime role and `DataSource` pool for `:server` alongside a `tayt` migration role.

## Decision Outcome

Chosen option: "Three `NOSUPERUSER` `LOGIN` roles (`tayt`, `tayt_admin`, `tayt_user`) provisioned at the cluster/infrastructure layer with distinct fail-closed passwords; three schemas (`tayt`, `tayt_admin`, `tayt_user`) all owned by `tayt` in Flyway `V1` with `USAGE`-only opt-in cross-schema visibility (`tayt_admin` granted default DML on `tayt_admin` and `tayt_user`; `tayt_user` granted default DML on `tayt_user`); and dual lazy Hikari pools (`@Primary` `tayt_user` + `@AdminDatabase` `tayt_admin`) in `:database` both probed via `SELECT 1`", because owning all three schemas under `tayt` completely eliminates runtime DDL rights while giving server administration and userland isolated connection pools, deterministic search paths (`<own_schema>, public`), and explicit per-table cross-schema read boundaries.

- **Cluster/Infra Role Layer**: Provisions `tayt` (owner of database `tayt`), `tayt_admin`, and `tayt_user` with `LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS`, role `search_path` defaults (`<own_schema>, public`), and four distinct fail-closed passwords (`TAYT_DATABASE_SUPERUSER_PASSWORD` isolated to `database`, plus `TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, `TAYT_DATABASE_USER_PASSWORD`).
- **Declarative Flyway `V1` Schema Layer**: Executed as `tayt`, creates `tayt`, `tayt_admin`, and `tayt_user` schemas owned by `tayt`, revokes `CREATE` on `public` from `PUBLIC` (preserving `USAGE` for PostGIS), revokes global default `EXECUTE` on functions created by `tayt` from `PUBLIC` (`ALTER DEFAULT PRIVILEGES FOR ROLE tayt REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC`), configures `ALTER DEFAULT PRIVILEGES FOR ROLE tayt` so `tayt_admin` receives default DML on `tayt_admin` and `tayt_user` and `tayt_user` receives default DML on `tayt_user`, and grants `USAGE` only (no default `SELECT`) for `tayt_admin` on `tayt` and for `tayt_user` on `tayt` and `tayt_admin`.
- **Runtime `:database` Wiring**: `DatabaseModuleConfiguration` exposes `@Primary` userland (`tayt_user`) and `@AdminDatabase` administration (`tayt_admin`) lazy Hikari `DataSource` and `JdbcClient` beans (`initializationFailTimeout = -1`), with `DatabaseHealthIndicator` reporting `UP` only when `SELECT 1` returns `1` on both pools.

### Consequences

- Good, because neither `tayt_user` nor `tayt_admin` holds `SUPERUSER`, `BYPASSRLS`, or `CREATE` DDL privileges on any schema, confining all schema mutations to `:migration` (`tayt`).
- Good, because `tayt.flyway_schema_history` and future internal `tayt` / `tayt_admin` tables remain unreadable to lower privilege tiers unless explicitly granted `SELECT` per table in a reviewed migration.
- Good, because making `tayt_user` `@Primary` ensures ordinary repositories and queries default to the most restricted userland role while administrative code opts in explicitly via `@AdminDatabase`.
- Bad, because `:server` maintains two HikariCP connection pools against PostgreSQL and operators must supply separate fail-closed credentials per role.
- Bad, because every future Flyway migration creating a table in `tayt` or `tayt_admin` that lower tiers must read requires an explicit `GRANT SELECT ON <schema>.<table> TO <role>` statement.

### Confirmation

- `V1__initialize_schemas_and_privileges.sql` in `:migration` declaratively defines the three `tayt`-owned schemas, `public` `CREATE` revocation, `USAGE` grants, and `ALTER DEFAULT PRIVILEGES` rules.
- `compose.yaml` and Cucumber tests in `:integration` enforce fail-closed behavior whenever any of the four role password variables is unset or empty.
- Unit tests in `:database` and `:server` and end-to-end Compose scenarios in `:integration` verify that `:server` authenticates and passes `SELECT 1` readiness checks across both `tayt_user` and `tayt_admin` pools.

## Pros and Cons of the Options

### Three `NOSUPERUSER` roles, `tayt`-owned schemas with opt-in cross-schema reads, and dual `:database` pools

`tayt` owns all three schemas and runs DDL; `tayt_admin` and `tayt_user` connect via separate lazy pools in `:database` with DML-only grants and per-table cross-schema `SELECT` opt-in.

- Good, because runtime connections cannot create, alter, or drop tables/functions even in their own default schema.
- Good, because `NOBYPASSRLS` on all application roles ensures future Row-Level Security policies on `tayt_user` tables cannot be silently bypassed by superuser attributes.
- Neutral, because PostGIS remains in `public` (`USAGE` only, `CREATE` revoked) accessible via `<own_schema>, public` search paths.
- Bad, because managing four role-scoped password variables in local Compose requires four `export` lines (or an untracked `.env` script).

### Per-role schema `AUTHORIZATION` (`tayt_admin` owns `tayt_admin`, `tayt_user` owns `tayt_user`)

Assign PostgreSQL schema ownership directly to each runtime role and grant `tayt` membership in both roles.

- Good, because schema names and PostgreSQL owner columns match 1:1.
- Bad, because PostgreSQL schema owners automatically retain unrevocable `CREATE` and `DROP` DDL capabilities within their owned schema, allowing runtime userland connections to mutate schema objects.

### Single runtime role and `DataSource` pool in `:server`

Keep one shared runtime database role for all `:server` traffic and use `tayt` only for migrations.

- Good, because `:server` configures only one HikariCP pool and three passwords instead of four.
- Bad, because **Studio** / **Individual** userland requests share the exact same database role and privileges as platform-wide server administration, eliminating database-enforced privilege separation between userland and administration.

## More Information

- Related change: `openspec/changes/add-flyway-and-database-roles/design.md`
- Related specs: `openspec/changes/add-flyway-and-database-roles/specs/database-migrations/spec.md`, `openspec/changes/add-flyway-and-database-roles/specs/database-infrastructure/spec.md`
- Revisit trigger: When PgBouncer or external IAM/certificate database authentication replaces static password environment variables, or when multi-tenant Row-Level Security (`TenantTransactionRunner`) policies are layered onto `tayt_user` and `tayt_admin` table access.

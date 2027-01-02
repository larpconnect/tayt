# Architecture Decision Records

This directory records the accepted architectural decisions governing **Tayt** (**Skein**). Each record captures the context, options considered, decision, and consequences for a durable structural or cross-cutting choice.

## Accepted Decisions

| ADR | Title | Status | Date |
| --- | --- | --- | --- |
| [ADR-0001](0001-centralize-build-and-quality-gates-in-convention-plugins.md) | Centralize Build and Quality Gates in `build-logic` Convention Plugins | Accepted | 2026-12-21 |
| [ADR-0002](0002-centralize-versions-in-catalog-and-platforms.md) | Centralize Versions in `gradle/libs.versions.toml` and Dual Java Platforms (`:parent` and `:bom`) | Accepted | 2026-12-21 |
| [ADR-0003](0003-explicit-spring-module-configuration.md) | Explicit Spring Module Configuration Assembled at `:server` | Accepted | 2026-12-22 |
| [ADR-0004](0004-spec-first-openapi-with-dual-drift-guards.md) | Spec-First OpenAPI 3.1 JSON Contracts with Dual Drift Guards | Accepted | 2026-12-22 |
| [ADR-0005](0005-standalone-spring-free-flyway-migration-cli.md) | Standalone Spring-Free Flyway `:migration` CLI | Accepted | 2026-12-23 |
| [ADR-0006](0006-three-tier-postgresql-role-and-schema-isolation.md) | Three-Tier PostgreSQL Role and Schema Isolation with Dual Runtime Pools | Accepted | 2026-12-23 |
| [ADR-0007](0007-govern-frontend-module-via-tayt-frontend-convention-plugin.md) | Govern `:frontend` via `tayt-frontend` Convention Plugin | Accepted | 2026-12-24 |
| [ADR-0008](0008-serve-frontend-from-unprivileged-caddy-behind-haproxy-split-routing.md) | Serve Frontend from Unprivileged Caddy Behind HAProxy Split Routing | Accepted | 2026-12-24 |
| [ADR-0009](0009-partition-normalized-identity-and-oauth-tables-across-rls-userland-and-admin-schemas.md) | Partition 3NF–5NF User Identity and OIDC Tables Across `tayt_user` RLS and `tayt_admin` | Accepted | 2026-12-25 |
| [ADR-0010](0010-authenticate-browser-sessions-via-thin-spring-bff-oidc-and-hashed-database-cookies.md) | Authenticate Browser Sessions via Thin-Spring `/api/auth/*` BFF OIDC and Hashed Database Cookies | Superseded by [ADR-0015](0015-adopt-spring-security-filter-chain-spa-csrf-and-hashed-admin-storage-spis.md) | 2026-12-25 |
| [ADR-0011](0011-use-uuidv7-by-default-with-uuidv4-public-ids-for-users-and-studios-and-forbid-sequential-ids.md) | Non-Sequential UUIDv7 Entity Keys with UUIDv4 Public Identifiers for Users and Studios | Accepted | 2026-12-25 |
| [ADR-0012](0012-standardize-structured-ecs-logging-and-in-process-opentelemetry-correlation.md) | ECS Structured Server Logging, Plain-Text Test Logback, and Quiet-by-Default OpenTelemetry Correlation | Accepted | 2026-12-26 |
| [ADR-0013](0013-adopt-google-aip-resource-oriented-http-json-conventions-under-api-v1.md) | Google AIP Resource-Oriented HTTP/JSON Conventions Under `/api/v1` | Accepted | 2026-12-26 |
| [ADR-0014](0014-expose-read-only-admin-tables-to-userland-and-decompose-optional-profile-facts.md) | Read-Only `tayt_admin` Lifecycle/Reference Tables for `tayt_user` and `1:0..1` Optional Profile Projections | Accepted | 2026-12-26 |
| [ADR-0015](0015-adopt-spring-security-filter-chain-spa-csrf-and-hashed-admin-storage-spis.md) | Adopt Spring Security 7 `SecurityFilterChain`, SPA CSRF (`XSRF-TOKEN`), and Hashed `tayt_admin` Storage SPIs | Accepted | 2026-12-27 |
| [ADR-0016](0016-standardize-layered-yaml-configtree-and-explicit-record-configuration-properties.md) | Standardize Runtime Configuration on Layered Spring Boot YAML, `configtree` Secret Mounts, and Module-Scoped `@EnableConfigurationProperties` Java 25 Records | Accepted | 2026-12-28 |
| [ADR-0017](0017-partition-instance-admins-and-directory-readable-studios-with-non-uuid-aliases.md) | Partition Platform `instance_admins` and Directory-Readable `tayt_user.studios` with Non-UUID `[a-z]` Kebab-Case Aliases | Accepted | 2026-12-29 |
| [ADR-0018](0018-deliver-studio-magic-link-invites-via-fragment-tokens-and-hashed-admin-storage.md) | Deliver Single-Use Studio Magic-Link Invites via Fragment-Preserved Bearer Tokens and Hashed `tayt_admin` Storage | Accepted | 2026-12-29 |
| [ADR-0019](0019-govern-studio-approval-requests-via-cross-table-alias-registry-and-dual-visibility-moderation-tables.md) | Govern Studio Approval Requests via a Cross-Table Alias Registry and Dual-Visibility 3NF–5NF Moderation Tables | Accepted | 2026-12-30 |

## Related Documentation

- [Repository Overview](../README.md)
- [System Design](../DESIGN.md)
- [Business Glossary](../glossary/business.md)
- [Technical Glossary](../glossary/technical.md)

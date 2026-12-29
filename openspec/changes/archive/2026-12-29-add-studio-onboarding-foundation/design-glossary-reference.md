# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal application name across container, component, database, and configuration architecture diagrams and decisions. |
| Skein | `glossary/business.md` | Public platform name referenced when framing external multi-tenant product context. |
| App | `glossary/business.md` | SolidJS browser application shell served by the Static Web Tier and extended with the signed-in Studios workspace card. |
| Studio | `glossary/business.md` | Core multi-tenant organization entity (`tayt_user.studios`, `/api/v1/studios`) created and queried in Slice 1. |
| User | `glossary/business.md` | Authenticated account holder subject to onboarding completion, registration mode, and ownership quota checks. |
| Profile | `glossary/business.md` | Portable User-owned record using `1:0..1` optional projections (`ADR-0014`), whose onboarding completion gates self-serve Studio creation. |
| Studio Admin | `glossary/business.md` | Tenant owner recorded in `tayt_user.studio_admins` with non-recursive own-row RLS visibility in Slice 1. |
| Instance Admin | `glossary/business.md` | Platform-wide operator persisted in `tayt_admin.instance_admins`, bootstrapped via `tayt.admin.bootstrap-emails`, and exempt from Studio creation mode and quota limits. |
| Event | `glossary/business.md` | Future Studio-hosted gathering whose foreign keys motivate placing `studios` in `tayt_user`. |
| Venue | `glossary/business.md` | Future Event location entity referencing `tayt_user` domain tables. |
| Registration | `glossary/business.md` | Future Participant-to-Event signup entity referencing `tayt_user` domain tables. |
| Schedule | `glossary/business.md` | Future Event timetable explicitly excluded from Slice 1's Studio onboarding scope. |
| Superuser | `glossary/business.md` | Future delegated Studio staff role explicitly excluded from Slice 1's initial ownership model. |
| Alias | `glossary/business.md` | Disjoint `[a-z]`-leading non-UUID kebab-case Studio slug (`3..63` chars) enforced across SQL, OpenAPI `3.1`, `:common`, and `:frontend`. |
| Steel Wire | `glossary/technical.md` | End-to-end slicing approach partitioning Studio registration into Slice 1 (foundation), Slice 2 (magic-link invites), and Slice 3 (admin approval). |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` non-null default across new records, SPIs, repositories, and configuration bindings. |
| Version Catalog | `glossary/technical.md` | Centralized `gradle/libs.versions.toml` dependency manifest (unchanged in Slice 1). |
| Java Platform | `glossary/technical.md` | `:parent` and `:bom` dependency-constraint modules governing Java subprojects. |
| Module Configuration | `glossary/technical.md` | Explicit `@Configuration(proxyBeanMethods = false)` classes (`ApiModuleConfiguration` and `DatabaseModuleConfiguration`) wiring module beans. |
| Module Composition Root | `glossary/technical.md` | `ServerApplication` in `:server` assembling library Module Configurations and binding `AdminProperties` and `StudioProperties`. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress (`haproxy`) routing `/api/*` and `/healthz` to `:server` and static assets to `frontend`. |
| Static Web Tier | `glossary/technical.md` | Unprivileged read-only Caddy container (`frontend`) serving the compiled SolidJS bundle without SPA history-fallback rewrites. |
| Correlation ID | `glossary/technical.md` | 32-hex W3C `traceId` returned in `X-Trace-Id` headers and correlated with ECS JSON logs across `/api/v1/studios*`. |

# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Studio | `glossary/business.md` | Multi-tenant organization requested under `ADMIN_APPROVAL` and materialized upon Instance Admin `:approve`. |
| User | `glossary/business.md` | Authenticated account holder submitting, tracking, or cancelling Studio approval requests. |
| Instance Admin | `glossary/business.md` | Platform-wide operator reviewing the Studio request queue and approving or rejecting requests with shared and private notes. |
| Alias | `glossary/business.md` | Disjoint `[a-z]`-leading non-UUID kebab-case Studio slug reserved cross-table via `tayt_admin.reserved_studio_aliases`. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` non-null package default enforced across new `:common`, `:database`, `:api`, and `:server` types. |
| Module Configuration | `glossary/technical.md` | Explicit `@Configuration(proxyBeanMethods = false)` wiring classes (`ApiModuleConfiguration`, `DatabaseModuleConfiguration`). |
| Module Composition Root | `glossary/technical.md` | `:server` root binding YAML configuration, bulkheads, and application services. |
| IOSP-Lite | `glossary/technical.md` | Behavioral isolation rule separating orchestrators from internal logic and I/O calls. |
| Pure Factory Isolation | `glossary/technical.md` | Rule isolating `new` object instantiation outside Java `record` data carriers. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress (`haproxy`) fronting end-to-end Cucumber acceptance journeys. |
| Static Web Tier | `glossary/technical.md` | Unprivileged read-only Caddy container (`frontend`) serving the SolidJS workspace behind HAProxy. |

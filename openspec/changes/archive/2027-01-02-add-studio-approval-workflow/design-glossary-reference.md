# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name for the platform gaining `ADMIN_APPROVAL` Studio registration and dual-reason moderation. |
| Skein | `glossary/business.md` | Public-facing product name paired with Tayt in architectural context. |
| App | `glossary/business.md` | The SolidJS web client rendering requester Studio request and Instance Admin moderation workflows. |
| Studio | `glossary/business.md` | Multi-tenant organization materialized atomically in `tayt_user.studios` upon Instance Admin `:approve`. |
| User | `glossary/business.md` | Authenticated account holder who submits, tracks, or cancels Studio requests under `ADMIN_APPROVAL`. |
| Studio Admin | `glossary/business.md` | Top-level Studio owner recorded in `tayt_user.studio_admins` when a pending request is approved. |
| Superuser | `glossary/business.md` | Delegated Studio-wide staff tier noted as out-of-scope future Studio management work. |
| Organizer | `glossary/business.md` | Event-level host role noted as out-of-scope future Studio management work. |
| Logistics Staff | `glossary/business.md` | On-site operational volunteer role noted as out-of-scope future Studio management work. |
| Instance Admin | `glossary/business.md` | Platform-wide operator authorized to browse the global Studio request queue and approve or reject requests. |
| Alias | `glossary/business.md` | Disjoint `[a-z]`-leading non-UUID kebab-case slug reserved cross-table via `tayt_admin.reserved_studio_aliases`. |
| Steel Wire | `glossary/technical.md` | End-to-end vertical slicing strategy completing Slice 3 of multi-mode Studio onboarding. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` non-null package default enforced across `:common`, `:database`, `:api`, and `:server`. |
| Version Catalog | `glossary/technical.md` | Centralized `gradle/libs.versions.toml` dependency manifest requiring zero new libraries in this slice. |
| Java Platforms | `glossary/technical.md` | The `:parent` and `:bom` Gradle platform modules constraining dependency versions. |
| Module Configuration | `glossary/technical.md` | Explicit `@Configuration(proxyBeanMethods = false)` class per library module (`DatabaseModuleConfiguration`, `ApiModuleConfiguration`). |
| Module Composition Root | `glossary/technical.md` | `:server`'s `ServerApplication` assembling library Module Configurations. |
| Correlation ID | `glossary/technical.md` | W3C OpenTelemetry `traceId` / `X-Trace-Id` linking HTTP responses and ECS structured logs. |
| Static Web Tier | `glossary/technical.md` | Unprivileged read-only Caddy container (`frontend`) serving the compiled SolidJS bundle at `/`. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress (`haproxy`) routing `/api/*` and `/healthz` to `:server` and static assets to `frontend`. |

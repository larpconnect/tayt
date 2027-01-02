# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name for the platform gaining `ADMIN_APPROVAL` Studio registration and dual-reason request moderation. |
| Skein | `glossary/business.md` | Public-facing product name referenced when describing organizer-facing Studio request workflows. |
| Studio | `glossary/business.md` | Multi-tenant organization materialized atomically in `tayt_user.studios` when an Instance Admin approves a pending request. |
| User | `glossary/business.md` | Authenticated account holder who completes onboarding, submits or cancels Studio requests, and views shared moderation outcomes. |
| Studio Admin | `glossary/business.md` | Top-level tenant owner recorded in `tayt_user.studio_admins` when a Studio request is approved. |
| Instance Admin | `glossary/business.md` | Platform-wide operator authorized to browse the global Studio request queue and approve or reject requests with shared and private reasons. |
| Alias | `glossary/business.md` | Disjoint `[a-z]`-leading non-UUID kebab-case Studio slug reserved cross-table while a request is `PENDING` and released on `:reject` or `:cancel`. |
| Steel Wire | `glossary/technical.md` | End-to-end vertical slicing strategy completing Slice 3 (`ADMIN_APPROVAL`) of the four-mode Studio onboarding roadmap. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` non-null package default applied across new `:common`, `:database`, `:api`, and `:server` Studio request types. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress (`haproxy`) fronting `:server` and `frontend` during end-to-end Cucumber acceptance verification. |
| Static Web Tier | `glossary/technical.md` | Unprivileged read-only Caddy container (`frontend`) serving the SolidJS workspace behind HAProxy. |

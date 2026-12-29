# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name for the platform gaining foundational Studio onboarding and Instance Admin bootstrap capabilities. |
| Skein | `glossary/business.md` | Public-facing product name referenced when contrasting internal architecture with user-visible workspace terminology. |
| Studio | `glossary/business.md` | Multi-tenant organization, troupe, club, or collective resource (`tayt_user.studios`, `/api/v1/studios`) created and browsed through this change. |
| User | `glossary/business.md` | Authenticated account holder who completes User onboarding and creates or views Studios subject to registration mode and quota policies. |
| Profile | `glossary/business.md` | Portable User-owned personal record whose initial onboarding completion gates self-serve Studio creation. |
| Studio Admin | `glossary/business.md` | Top-level tenant owner recorded in `tayt_user.studio_admins` upon Studio creation and counted toward per-User self-serve ownership quotas. |
| Instance Admin | `glossary/business.md` | Platform-wide operator recorded in `tayt_admin.instance_admins` (bootstrapped via `tayt.admin.bootstrap-emails`) permitted to create Studios in any mode without quota limits and assign `ownerEmail`. |
| Alias | `glossary/business.md` | Human-shareable `[a-z]` kebab-case Studio slug (`3..63` chars, explicitly forbidden from matching UUID shapes) usable interchangeably with UUIDv4 `public_id` on `GET /api/v1/studios/{studio}`. |
| Steel Wire | `glossary/technical.md` | End-to-end vertical slicing strategy delivering Slice 1 (`ADMIN_ONLY` and `SELF_SERVE` foundation) across database, backend, API, frontend, and Cucumber tests before `INVITE_ONLY` and `ADMIN_APPROVAL`. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` non-null package default applied across new `:common`, `:database`, `:api`, and `:server` Studio types and configuration records. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress (`haproxy`) fronting `:server` and `frontend` during end-to-end Cucumber acceptance verification of Studio onboarding. |
| Static Web Tier | `glossary/technical.md` | Unprivileged read-only Caddy container (`frontend`) serving the updated SolidJS workspace bundle behind HAProxy. |

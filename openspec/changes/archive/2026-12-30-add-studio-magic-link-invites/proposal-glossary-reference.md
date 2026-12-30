# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name for the platform gaining `INVITE_ONLY` Studio registration and single-use magic-link Studio invitations. |
| Skein | `glossary/business.md` | Public-facing product name referenced when describing organizer-facing account creation and Studio invite flows. |
| App | `glossary/business.md` | SolidJS web application shell capturing `#invite=<token>` on boot and carrying pending invites across sign-in and User onboarding. |
| Studio | `glossary/business.md` | Multi-tenant organization, troupe, club, or collective created by redeeming a single-use magic-link invite on `POST /api/v1/studios`. |
| User | `glossary/business.md` | Authenticated account holder who signs in, completes User onboarding, inspects a pending invite, and redeems it to become initial Studio Admin. |
| Studio Admin | `glossary/business.md` | Top-level tenant owner recorded in `tayt_user.studio_admins` upon invite redemption and counted naturally toward future uninvited self-serve checks. |
| Instance Admin | `glossary/business.md` | Platform-wide operator authorized to mint, list, and revoke single-use Studio magic-link invites via `/api/v1/studioInvites*`. |
| Alias | `glossary/business.md` | Disjoint `[a-z]`-leading non-UUID kebab-case Studio slug validated identically during invite-backed Studio creation and projected on redeemed invite summaries. |
| Steel Wire | `glossary/technical.md` | End-to-end vertical slicing strategy delivering Slice 2 (`INVITE_ONLY` and single-use magic-link invites) across schema, backend, API, frontend, and Cucumber tests. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` non-null package default applied across new `:common`, `:database`, `:api`, and `:server` Studio invite types. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress (`haproxy`) fronting `:server` and `frontend` during end-to-end Cucumber acceptance verification without receiving `#invite=<token>` URL fragments over HTTP. |
| Static Web Tier | `glossary/technical.md` | Unprivileged read-only Caddy container (`frontend`) serving `/` for `/#invite=<token>` links while preserving HTTP `404` on unmapped paths. |

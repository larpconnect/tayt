# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Studio | `glossary/business.md` | Multi-tenant resource created via single-use `inviteToken` redemption across `:api`, `:database`, `:server`, `:frontend`, and `:integration`. |
| User | `glossary/business.md` | Authenticated individual completing OIDC sign-in and User onboarding before inspecting and redeeming a Studio magic-link invite. |
| Instance Admin | `glossary/business.md` | Platform-wide operator minting, listing, and revoking `studioInvites` across API and SolidJS workspace slices. |
| Alias | `glossary/business.md` | Disjoint `[a-z]`-leading non-UUID kebab-case Studio slug whose uniqueness conflict rolls back invite redemption without consuming the invite. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` package-level non-null invariant applied to all new `:common`, `:api`, `:database`, and `:server` types. |
| Module Configuration | `glossary/technical.md` | Explicit `ApiModuleConfiguration` and `DatabaseModuleConfiguration` Spring wiring classes (`ADR-0003`). |
| Module Composition Root | `glossary/technical.md` | `:server` (`ServerApplication`) binding `StudioProperties` and assembling service bulkheads (`ADR-0003`). |
| IOSP-Lite | `glossary/technical.md` | Behavioral isolation constraint separating orchestration methods from logic and external I/O across Java slices. |
| Pure Factory Isolation | `glossary/technical.md` | Constructor/object-instantiation isolation rule enforced across non-`record` Java classes. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress container (`haproxy`) verified in end-to-end Compose + Chromium magic-link scenarios. |
| Static Web Tier | `glossary/technical.md` | Unprivileged Caddy container (`frontend`) serving `/` for `/#invite=<token>` URLs while keeping `404` on unknown paths. |

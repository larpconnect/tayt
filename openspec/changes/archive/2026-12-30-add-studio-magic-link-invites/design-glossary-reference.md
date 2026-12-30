# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal application name across C4 container/component diagrams, configuration keys, and database schema boundaries. |
| Skein | `glossary/business.md` | Public-facing platform name referenced for user-visible Studio invitation workflows. |
| App | `glossary/business.md` | SolidJS browser application capturing `#invite=<token>` into `sessionStorage` and scrubbing the URL fragment. |
| Studio | `glossary/business.md` | Organizational tenant created atomically alongside `tayt_admin.studio_invite_redemptions` when an invite is redeemed. |
| User | `glossary/business.md` | Authenticated individual who signs in via Google OIDC, completes onboarding, inspects an invite, and redeems it. |
| Profile | `glossary/business.md` | Portable User details whose onboarding completion is required before redeeming a Studio invite. |
| Studio Admin | `glossary/business.md` | Initial owner recorded in `tayt_user.studio_admins` upon invite redemption. |
| Instance Admin | `glossary/business.md` | Platform operator authorized to mint, list, and revoke `studioInvites` resources on `@AdminDatabase`. |
| Event | `glossary/business.md` | Downstream multi-tenant domain entity referencing `tayt_user.studios` unchanged. |
| Venue | `glossary/business.md` | Downstream multi-tenant domain entity referencing `tayt_user.studios` unchanged. |
| Registration | `glossary/business.md` | Downstream multi-tenant domain entity referencing `tayt_user.studios` unchanged. |
| Alias | `glossary/business.md` | Disjoint `[a-z]`-leading non-UUID kebab-case Studio slug whose uniqueness conflict rolls back invite redemption cleanly. |
| Version Catalog | `glossary/technical.md` | `gradle/libs.versions.toml` dependency manifest (unchanged; zero new third-party libraries). |
| Java Platform | `glossary/technical.md` | `:parent` and `:bom` Gradle platforms constraining module versions (`ADR-0002`). |
| Module Configuration | `glossary/technical.md` | Explicit `@Configuration(proxyBeanMethods = false)` classes in `:api` and `:database` (`ADR-0003`). |
| Module Composition Root | `glossary/technical.md` | `:server` (`ServerApplication`) assembling library configurations and binding `StudioProperties`. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` package-level non-null guarantee across all new Java classes and records. |
| Correlation ID | `glossary/technical.md` | 32-hex OpenTelemetry `X-Trace-Id` propagated across `/api/v1/studioInvites*` responses and redacted ECS logs. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress container (`haproxy`) routing `/` and `/api/*` without ever seeing `#invite=<token>` URL fragments. |
| Static Web Tier | `glossary/technical.md` | Read-only Caddy container (`frontend`) serving `/` while keeping HTTP `404` on unmapped paths. |
| Steel Wire | `glossary/technical.md` | End-to-end vertical slicing strategy connecting Slice 1 (`ADMIN_ONLY`/`SELF_SERVE`), Slice 2 (`INVITE_ONLY`), and Slice 3 (`ADMIN_APPROVAL`). |

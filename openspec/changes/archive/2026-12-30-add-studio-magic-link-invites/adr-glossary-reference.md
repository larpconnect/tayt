# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Studio | `glossary/business.md` | Multi-tenant resource created atomically upon single-use magic-link invite redemption under `ADR-0017` and `ADR-0018`. |
| User | `glossary/business.md` | Authenticated account holder referenced across `ADR-0009`, `ADR-0011`, `ADR-0017`, and `ADR-0018`. |
| Profile | `glossary/business.md` | User-owned personal attributes decomposed into `1:0..1` projections under `ADR-0009` and `ADR-0014`. |
| Instance Admin | `glossary/business.md` | Platform-wide operator authorized to issue, list, and revoke `studioInvites` under `ADR-0017` and `ADR-0018`. |
| Alias | `glossary/business.md` | Disjoint `[a-z]`-leading non-UUID kebab-case Studio slug standardized by `ADR-0017`. |
| Java Platform | `glossary/technical.md` | `:parent` and `:bom` constraint modules established by `ADR-0002`. |
| Module Configuration | `glossary/technical.md` | Library `@Configuration(proxyBeanMethods = false)` boundary enforced by `ADR-0003`. |
| Module Composition Root | `glossary/technical.md` | `:server` assembly boundary established by `ADR-0003`. |
| Convention Plugin | `glossary/technical.md` | `tayt-frontend` and `build-logic` plugins referenced in `ADR-0001` and `ADR-0007`. |
| Static Web Tier | `glossary/technical.md` | Unprivileged Caddy static asset container established by `ADR-0008`. |
| Front Door Proxy | `glossary/technical.md` | HAProxy split-routing ingress established by `ADR-0008`. |
| Correlation ID | `glossary/technical.md` | `X-Trace-Id` W3C trace identifier standardized by `ADR-0012`. |

# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| User | `glossary/business.md` | Authenticated account holder submitting Studio requests and protected by own-row Row-Level Security. |
| Profile | `glossary/business.md` | User personal profile tables reviewed under `ADR-0009` and `ADR-0014`. |
| Studio | `glossary/business.md` | Multi-tenant organization governed by `ADR-0017`, `ADR-0018`, and `ADR-0019`. |
| Instance Admin | `glossary/business.md` | Platform-wide operator reviewing Studio approval requests with private moderation attribution. |
| Alias | `glossary/business.md` | Disjoint `[a-z]`-leading non-UUID kebab-case Studio slug reserved cross-table via `tayt_admin.reserved_studio_aliases`. |
| Java Platforms | `glossary/technical.md` | The `:parent` and `:bom` Gradle platform modules reviewed in `ADR-0002`. |
| Module Configuration | `glossary/technical.md` | Explicit `@Configuration(proxyBeanMethods = false)` class per library module reviewed in `ADR-0003`. |
| Module Composition Root | `glossary/technical.md` | `:server` root assembling library Module Configurations reviewed in `ADR-0003`. |
| Convention Plugin | `glossary/technical.md` | `tayt-frontend` Gradle convention plugin reviewed in `ADR-0007`. |
| Static Web Tier | `glossary/technical.md` | Unprivileged Caddy container (`frontend`) reviewed in `ADR-0008`. |
| Front Door Proxy | `glossary/technical.md` | HAProxy edge reverse proxy (`haproxy`) reviewed in `ADR-0008`. |
| Correlation ID | `glossary/technical.md` | W3C OpenTelemetry `X-Trace-Id` trace header reviewed in `ADR-0012`. |

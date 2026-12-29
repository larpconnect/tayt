# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Studio | `glossary/business.md` | Multi-tenant organization resource implemented across `:common`, `:migration`, `:database`, `:api`, `:server`, `:frontend`, and `:integration`. |
| User | `glossary/business.md` | Authenticated account holder subject to onboarding, registration mode, and ownership quota enforcement. |
| Instance Admin | `glossary/business.md` | Platform-wide operator bootstrapped from `tayt.admin.bootstrap-emails` into `tayt_admin.instance_admins`. |
| Alias | `glossary/business.md` | `[a-z]`-leading non-UUID kebab-case Studio identifier implemented in `StudioAlias`, SQL `CHECK` constraints, OpenAPI `3.1`, and TypeScript helpers. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` package non-null contract enforced across all new Java types. |
| Module Configuration | `glossary/technical.md` | `ApiModuleConfiguration` and `DatabaseModuleConfiguration` wiring new web and JDBC beans without classpath scanning. |
| Module Composition Root | `glossary/technical.md` | `ServerApplication` binding `AdminProperties` and `StudioProperties` via `@EnableConfigurationProperties`. |
| IOSP-Lite | `glossary/technical.md` | Method-level separation of orchestration from logic and external I/O enforced across new controllers, repositories, and services. |
| Pure Factory Isolation | `glossary/technical.md` | Constructor-isolation rule confining `new` instantiation outside `record` types to dedicated pure factory methods. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress container (`haproxy`) exercised in `:integration` Cucumber acceptance scenarios. |
| Static Web Tier | `glossary/technical.md` | Unprivileged Caddy container (`frontend`) serving the updated SolidJS workspace UI in `:integration` tests. |

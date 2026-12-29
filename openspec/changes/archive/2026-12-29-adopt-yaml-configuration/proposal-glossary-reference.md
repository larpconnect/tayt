# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name of the platform standardizing runtime configuration around layered Spring Boot YAML files and typed Java 25 records. |
| Studio | `glossary/business.md` | Upcoming multi-tenant organization domain whose instance-level registration modes and limits motivate replacing flat environment-variable bridges with hierarchical YAML configuration. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` package-level non-null default enforced across all `@ConfigurationProperties` and domain `*Settings` records. |
| Module Configuration | `glossary/technical.md` | Explicit `@Configuration(proxyBeanMethods = false)` classes (`ApiModuleConfiguration` and `DatabaseModuleConfiguration`) registering module-scoped `@EnableConfigurationProperties` bindings without classpath scanning. |
| Module Composition Root | `glossary/technical.md` | `ServerApplication` in `:server` assembling library Module Configurations alongside `:server`'s own `@EnableConfigurationProperties` bindings and layered `application.yaml`. |
| IOSP-Lite | `glossary/technical.md` | Behavioral isolation rule separating configuration orchestration methods from validation logic and external adapter instantiation. |
| Pure Factory Isolation | `glossary/technical.md` | Rule isolating `new` object creation inside pure factory methods outside Java `record` data carriers. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress (`haproxy`) fronting `:server` and `frontend` in Docker Compose acceptance tests exercising external `/etc/tayt/tayt.yaml` configuration. |
| Static Web Tier | `glossary/technical.md` | Unprivileged read-only Caddy container (`frontend`) serving the compiled web bundle alongside `:server` in the simplified `compose.yaml` topology. |
| Ephemeral Credential | `glossary/technical.md` | Per-run `SecureRandom` database passwords and OIDC stub secrets injected via environment and secret-tree mounts during `:integration` verification. |

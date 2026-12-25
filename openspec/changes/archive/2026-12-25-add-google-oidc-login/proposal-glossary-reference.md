# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name of the platform gaining 3NF–5NF identity tables, Thin-Spring OIDC orchestration, and browser authentication views. |
| Skein | `glossary/business.md` | Public product name displayed in the signed-out welcome and signed-in workspace views of the web shell. |
| App | `glossary/business.md` | Browser-facing SolidJS web application transitioning between signed-out and signed-in views based on `/api/auth/session`. |
| Individual | `glossary/business.md` | Real human being who becomes a global `User` upon authenticating with an account. |
| User | `glossary/business.md` | An Individual holding an authenticated account anchored in `tayt_user.users`. |
| Profile | `glossary/business.md` | Portable personal details (`tayt_user.user_profiles`, starting with `display_name`) owned by the User and rendered in the signed-in view. |
| Participant | `glossary/business.md` | Event attendee concept intentionally kept local to future Studio rosters rather than creating unauthenticated rows in `tayt_user.users`. |
| Studio | `glossary/business.md` | Multi-tenant organization boundary whose upcoming workflows build on authenticated User identity and PostgreSQL Row-Level Security. |
| Walking Skeleton | `glossary/technical.md` | Completed baseline infrastructure slice upon which this first domain authentication feature builds. |
| Steel Wire | `glossary/technical.md` | End-to-end delivery slice spanning Flyway DDL, dual-pool JDBC + RLS, OpenAPI `/api/auth/*`, SolidJS views, and Chromium E2E tests. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress (`haproxy`) forwarding `/api/auth/*` traffic to `:server` alongside `/healthz` with zero proxy path changes. |
| Static Web Tier | `glossary/technical.md` | Hardened Caddy container (`frontend`) serving the compiled SolidJS bundle under strict `default-src 'self'` CSP headers. |
| Version Catalog | `glossary/technical.md` | Centralized `gradle/libs.versions.toml` manifest declaring BOM-managed `spring-security-oauth2-jose` coordinates. |
| Java Platform | `glossary/technical.md` | The `:parent` and `:bom` Gradle platform modules governing external BOM versions and internal Java module constraints. |
| Module Configuration | `glossary/technical.md` | Explicit `@Configuration(proxyBeanMethods = false)` classes (`ApiModuleConfiguration` and `DatabaseModuleConfiguration`) wired without component scanning. |
| Module Composition Root | `glossary/technical.md` | `ServerApplication` in `:server` assembling `:api`, `:database`, and Google OIDC orchestration beans. |
| Package-to-Module Parity | `glossary/technical.md` | Structural rule keeping each Java module confined to `org.larpconnect.tayt.<module>` with mutual independence between `:api` and `:database`. |
| Null-Marked | `glossary/technical.md` | JSpecify default non-null package contract enforced across all new auth, database, and server packages. |
| IOSP-Lite | `glossary/technical.md` | Behavioral isolation rule separating orchestrators from logic and external JDBC/HTTP operations across auth and persistence classes. |
| Pure Factory Isolation | `glossary/technical.md` | Rule isolating `new` object instantiation into dedicated factory methods outside Java `record` carriers. |
| Ephemeral Credential | `glossary/technical.md` | Per-run `SecureRandom` database passwords and ephemeral RS256 OIDC test keys provisioned hermetically inside `:integration`. |

# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name of the platform gaining 3NF–5NF onboarding and portable Profile tables and Google AIP `/api/v1` endpoints. |
| Skein | `glossary/business.md` | Public product name presented in the post-login onboarding flow and signed-in workspace of the web shell. |
| App | `glossary/business.md` | Browser-facing SolidJS web application gating workspace access on onboarding completion and supporting inline Profile editing. |
| Individual | `glossary/business.md` | Real human being who holds an authenticated User account and manages their own portable Profile details. |
| User | `glossary/business.md` | Authenticated account holder anchored in `tayt_user.users` who completes initial onboarding and edits their Profile. |
| Profile | `glossary/business.md` | Portable personal details belonging to the User (`displayName`, optional `pronouns`, and optional free-text `background` bio) exposed as the `users/{user}/profile` singleton resource. |
| Studio | `glossary/business.md` | Multi-tenant organization boundary across which a User's portable Profile details are reused rather than owned by any single group. |
| Steel Wire | `glossary/technical.md` | End-to-end feature slice spanning Flyway `V3` DDL, dual-pool JDBC + RLS repositories, AIP-aligned OpenAPI `/api/v1` endpoints, SolidJS onboarding/editing views, and Chromium Cucumber tests. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress (`haproxy`) routing `/api/v1/*` requests to `:server` via its existing `/api/*` rule with zero proxy changes. |
| Static Web Tier | `glossary/technical.md` | Unprivileged read-only Caddy container (`frontend`) serving the compiled SolidJS onboarding and workspace UI under strict `default-src 'self'` CSP. |
| Module Configuration | `glossary/technical.md` | Explicit `@Configuration(proxyBeanMethods = false)` classes (`ApiModuleConfiguration` and `DatabaseModuleConfiguration`) registering new controllers and repositories without component scanning. |
| Module Composition Root | `glossary/technical.md` | `ServerApplication` in `:server` assembling `:api`, `:database`, bounded `Caffeine` preset caching, and profile/onboarding orchestration beans. |
| Package-to-Module Parity | `glossary/technical.md` | Structural rule keeping each module confined to `org.larpconnect.tayt.<module>` and preserving mutual independence between `:api` and `:database`. |
| Null-Marked | `glossary/technical.md` | JSpecify default non-null package contract enforced across all new API, database, test, and server classes. |
| IOSP-Lite | `glossary/technical.md` | Behavioral isolation rule separating orchestrator methods from internal logic and external JDBC/cache operations. |
| Pure Factory Isolation | `glossary/technical.md` | Rule isolating `new` instantiations into dedicated pure factory methods outside Java `record` data carriers. |
| Correlation ID | `glossary/technical.md` | W3C OpenTelemetry 32-hex `X-Trace-Id` response header emitted across all new `/api/v1/*` responses and `ProblemDetail` errors. |
| Ephemeral Credential | `glossary/technical.md` | Per-run `SecureRandom` database passwords and ephemeral RS256 OIDC keys used by `:integration` to test onboarding and Profile persistence hermetically. |

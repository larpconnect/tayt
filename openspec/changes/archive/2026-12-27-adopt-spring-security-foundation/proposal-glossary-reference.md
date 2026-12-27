# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name of the platform migrating browser authentication and session enforcement onto Spring Security 7. |
| Skein | `glossary/business.md` | Public product name rendered in the web shell whose mutating API calls adopt `XSRF-TOKEN` / `X-XSRF-TOKEN` SPA CSRF headers. |
| App | `glossary/business.md` | Browser-facing SolidJS web application interacting with `/api/auth/*` and `/api/v1/*` endpoints using session and CSRF cookies. |
| Individual | `glossary/business.md` | Real human being authenticating via Google OIDC (and future Passkey or Magic Link ceremonies) to access a User account. |
| User | `glossary/business.md` | Authenticated account holder anchored in `tayt_user.users` resolved into `@AuthenticationPrincipal` across `/api/v1/*` requests. |
| Profile | `glossary/business.md` | Portable personal details belonging to the User managed via `/api/v1/users/{user}/profile` using pre-authenticated principal injection. |
| Studio | `glossary/business.md` | Multi-tenant organization boundary across which authenticated User sessions and future step-up factor rules apply. |
| Steel Wire | `glossary/technical.md` | End-to-end foundation slice spanning Flyway `V4` factor DDL, `:database` session factor persistence, `:server` `SecurityFilterChain`, `:api` `@AuthenticationPrincipal` controllers, `:frontend` SPA CSRF propagation, and `:integration` verification. |
| Version Catalog | `glossary/technical.md` | Centralized `gradle/libs.versions.toml` manifest declaring BOM-managed Spring Boot 4.2 and Spring Security 7 coordinates. |
| Java Platform | `glossary/technical.md` | `:parent` and `:bom` Gradle platform modules constraining Spring Boot 4.2, Spring Security 7, and internal module versions. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress (`haproxy`) forwarding `/healthz`, `/api/auth/*`, and `/api/v1/*` to `:server` while preserving `application/problem+json` error statuses. |
| Static Web Tier | `glossary/technical.md` | Unprivileged read-only Caddy container (`frontend`) serving the compiled SolidJS bundle under strict `default-src 'self'` CSP. |
| Internal Management Port | `glossary/technical.md` | Isolated port `8081` on `:server` exposing Spring Actuator health probes permitted anonymously by the security filter chain. |
| Liveness Probe | `glossary/technical.md` | `/actuator/health/liveness` operational endpoint on `:8081` probed by HAProxy and container healthchecks without authentication. |
| Readiness Probe | `glossary/technical.md` | `/actuator/health/readiness` operational endpoint on `:8081` evaluating dual-pool database and drain readiness without authentication. |
| Module Configuration | `glossary/technical.md` | Explicit `@Configuration(proxyBeanMethods = false)` classes (`ApiModuleConfiguration` and `DatabaseModuleConfiguration`) wiring module beans without broad scanning. |
| Module Composition Root | `glossary/technical.md` | `ServerApplication` and `:server` security configuration assembling `:api`, `:database`, and the Spring Security 7 `SecurityFilterChain`. |
| Package-to-Module Parity | `glossary/technical.md` | Structural invariant keeping each Gradle module confined to `org.larpconnect.tayt.<module>` and keeping `:common`, `:database`, and `:migration` free of Spring Security. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` non-null default contract enforced across all `:api`, `:database`, and `:server` security adapters and principals. |
| IOSP-Lite | `glossary/technical.md` | Behavioral isolation rule separating orchestrator methods from internal logic and external JDBC or OIDC HTTP operations. |
| Pure Factory Isolation | `glossary/technical.md` | Rule isolating `new` instantiations into dedicated pure factory methods outside Java `record` data carriers. |
| Correlation ID | `glossary/technical.md` | W3C OpenTelemetry 32-hex `X-Trace-Id` response header emitted across both Spring MVC endpoints and `SecurityFilterChain` ceremony responses/errors. |
| Ephemeral Credential | `glossary/technical.md` | Per-run `SecureRandom` database passwords and ephemeral RS256 OIDC keys used by `:integration` to test Spring Security OIDC and session factor flows hermetically. |

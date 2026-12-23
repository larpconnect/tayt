# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name of the platform gaining PostgreSQL 19 + PostGIS database infrastructure. |
| Walking Skeleton | `glossary/technical.md` | Existing minimal end-to-end serving slice extended here with live PostgreSQL + PostGIS connectivity. |
| Front Door Proxy | `glossary/technical.md` | The HAProxy ingress container fronting `:server` while keeping `:server` and `database` private to the Compose network. |
| Module Composition Root | `glossary/technical.md` | The `:server` entry-point module (`ServerApplication`) explicitly importing `ApiModuleConfiguration` and `DatabaseModuleConfiguration`. |
| Version Catalog | `glossary/technical.md` | Centralized `gradle/libs.versions.toml` manifest updated with Spring Boot JDBC and PostgreSQL driver coordinates. |
| Java Platform | `glossary/technical.md` | The `:parent` and `:bom` Gradle platform modules governing external BOMs/constraints and internal module alignment including `:database`. |
| Convention Plugin | `glossary/technical.md` | Shared `build-logic` plugin (`tayt-library`) applied to `:database` to enforce formatting, static analysis, and coverage gates. |
| Package-to-Module Parity | `glossary/technical.md` | Structural invariant requiring `:database` to own exclusively `org.larpconnect.tayt.database`. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` package contract enforced across `org.larpconnect.tayt.database` and its subpackages. |
| Module Configuration | `glossary/technical.md` | The single explicit public `@Configuration(proxyBeanMethods = false)` class (`DatabaseModuleConfiguration`) exposed by `:database`. |
| IOSP-Lite | `glossary/technical.md` | Behavioral isolation rule separating orchestration from JDBC query execution and health mapping in `:database`. |
| Pure Factory Isolation | `glossary/technical.md` | Constructor isolation rule restricting `new` object creation outside `record` types to dedicated factory methods in `:database`. |
| Readiness Probe | `glossary/technical.md` | Internal `/actuator/health/readiness` endpoint on `:8081` updated to include the `:database` `SELECT 1` contributor. |
| Internal Management Port | `glossary/technical.md` | Isolated port `8081` on `:server` serving Spring Actuator liveness and readiness probes inside the trusted network. |
| Liveness Probe | `glossary/technical.md` | Internal `/actuator/health/liveness` endpoint on `:8081` kept independent of PostgreSQL availability to prevent restart loops. |
| Ephemeral Credential | `glossary/technical.md` | Per-run `SecureRandom` database password generated at runtime for `TAYT_DATABASE_PASSWORD` instead of committing static secrets. |
| Static Web Tier | `glossary/technical.md` | Static asset serving container explicitly excluded from this database infrastructure slice. |

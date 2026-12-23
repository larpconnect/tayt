# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name of the platform gaining Flyway schema migrations and three-tier PostgreSQL role/schema separation. |
| Studio | `glossary/business.md` | Organization tenant tier served at runtime by the userland `tayt_user` PostgreSQL role and schema. |
| Individual | `glossary/business.md` | Person-level tier served alongside Studios at runtime by the userland `tayt_user` PostgreSQL role and schema. |
| Convention Plugin | `glossary/technical.md` | Shared `build-logic` plugin (`tayt-application`) applied to `:migration` to enforce formatting, static analysis, and coverage gates. |
| Version Catalog | `glossary/technical.md` | Centralized `gradle/libs.versions.toml` manifest updated with BOM-managed Flyway, HikariCP, and Logback coordinates. |
| Java Platform | `glossary/technical.md` | The `:parent` and `:bom` Gradle platform modules governing external BOMs/constraints and internal module alignment including `:migration`. |
| Package-to-Module Parity | `glossary/technical.md` | Structural invariant requiring `:migration` to own exclusively `org.larpconnect.tayt.migration`. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` package contract enforced across `org.larpconnect.tayt.migration` and updated `:database` packages. |
| IOSP-Lite | `glossary/technical.md` | Behavioral isolation rule separating CLI/health orchestration from Flyway and JDBC operations across `:migration` and `:database`. |
| Pure Factory Isolation | `glossary/technical.md` | Constructor isolation rule restricting `new` object creation outside `record` types to dedicated factory methods. |
| Module Configuration | `glossary/technical.md` | Explicit `@Configuration(proxyBeanMethods = false)` class (`DatabaseModuleConfiguration`) in `:database` updated to wire dual `tayt_user` and `tayt_admin` pools and dual `SELECT 1` probes. |
| Module Composition Root | `glossary/technical.md` | The `:server` entry-point module (`ServerApplication`) remaining the sole Spring composition root while `:migration` stays Spring-free. |
| Readiness Probe | `glossary/technical.md` | Internal `/actuator/health/readiness` endpoint on `:8081` evaluating the dual-pool `:database` `SELECT 1` health contributor. |
| Internal Management Port | `glossary/technical.md` | Isolated port `8081` on `:server` serving Spring Actuator liveness and readiness probes inside the trusted network. |
| Liveness Probe | `glossary/technical.md` | Internal `/actuator/health/liveness` endpoint on `:8081` kept independent of PostgreSQL availability to prevent restart loops. |
| Ephemeral Credential | `glossary/technical.md` | Per-run `SecureRandom` passwords generated at runtime for the four role-scoped database password variables instead of static secrets. |

# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name of the application whose serving infrastructure is being bootstrapped. |
| Walking Skeleton | `glossary/technical.md` | Minimal runnable end-to-end slice proving build, API contract, reverse proxy, containerization, and acceptance testing. |
| Front Door Proxy | `glossary/technical.md` | The HAProxy ingress container routing `/healthz`, denying `/actuator/*`, probing liveness, and returning `500` JSON on backend unavailability. |
| Java Platform | `glossary/technical.md` | The `:parent` and `:bom` Gradle platform modules governing external and internal dependency constraints. |
| Null-Marked | `glossary/technical.md` | JSpecify `@NullMarked` package default applied across `:api`, `:server`, and `:integration`. |
| IOSP-Lite | `glossary/technical.md` | Behavioral isolation rule separating orchestration methods from logic and external integration methods in `:api` and `:server`. |
| Pure Factory Isolation | `glossary/technical.md` | Constructor isolation rule restricting `new` instantiation outside `record` types to dedicated factory methods. |
| Module Configuration | `glossary/technical.md` | The single explicit public `@Configuration(proxyBeanMethods = false)` class exposed by `:api`. |
| Module Composition Root | `glossary/technical.md` | The `:server` entry-point module explicitly importing `:api`'s configuration and launching Spring Boot. |
| Liveness Probe | `glossary/technical.md` | Spring Actuator `/actuator/health/liveness` endpoint exposed on `:8081` and probed by HAProxy. |
| Readiness Probe | `glossary/technical.md` | Spring Actuator `/actuator/health/readiness` endpoint exposed on `:8081` alongside public `/healthz` evaluation. |
| Internal Management Port | `glossary/technical.md` | Port `8081` on `:server` isolating Spring Actuator probes inside the internal Docker network away from `:8080`. |
| Static Web Tier | `glossary/technical.md` | Static asset container explicitly excluded from this bootstrap serving slice. |
| Version Catalog | `glossary/technical.md` | Centralized `gradle/libs.versions.toml` manifest updated with Spring Boot, schema-validation, Cucumber, Testcontainers, and ArchUnit versions. |
| Package-to-Module Parity | `glossary/technical.md` | Structural invariant enforced by ArchUnit ensuring each Java module owns only `org.larpconnect.tayt.<module>`. |
| Convention Plugin | `glossary/technical.md` | Shared `build-logic` Gradle plugin (`tayt-library`, `tayt-application`, `tayt-platform`) enforcing quality gates on new modules. |

## MODIFIED Requirements

### Requirement: Self-contained Docker Compose serving stack with Front Door Proxy
The repository SHALL define a self-contained `compose.yaml` (`docker/server/`, `docker/haproxy/`, `docker/database/`) running `haproxy` (**Front Door Proxy**), `server` (running pre-launch `:migration` as `tayt`, scrubbing migration credentials, and `exec`-ing `:server` as `tayt_user`/`tayt_admin`), and `database` on an internal network with four fail-closed role passwords and only `haproxy` published on the host.

#### Scenario: Healthy Compose stack serves 200 UP at /healthz through the Front Door Proxy
- **GIVEN** the `compose.yaml` stack is started from a clean checkout with `TAYT_DATABASE_SUPERUSER_PASSWORD`, `TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, and `TAYT_DATABASE_USER_PASSWORD` supplied and `database` and `server` complete initialization and pre-launch Flyway migration
- **WHEN** an external client sends `GET /healthz` to the **Front Door Proxy**
- **THEN** the **Front Door Proxy** forwards the request to `:server`, `:server` verifies `SELECT 1` across both `tayt_user` and `tayt_admin` pools against `database`, and the **Front Door Proxy** returns HTTP `200` with `Content-Type: application/json` and body `{"status": "UP"}` conforming to `openapi.json`

#### Scenario: Live but unhealthy server returns 500 DOWN through the Front Door Proxy
- **GIVEN** the `compose.yaml` stack is running, `:server`'s **Liveness Probe** on `:8081` remains `UP`, and either `:server`'s drain/readiness state degrades or the `database` service becomes unreachable
- **WHEN** an external client sends `GET /healthz` to the **Front Door Proxy**
- **THEN** the **Front Door Proxy** forwards `:server`'s HTTP `500` response with `Content-Type: application/json` and body `{"status": "DOWN"}` conforming to `openapi.json`

### Requirement: Automated Cucumber acceptance and ArchUnit verification in `:integration`
The `:integration` module MUST contain exclusively Cucumber integration tests and ArchUnit architectural restriction tests, and `./gradlew check` SHALL execute both suites—booting `compose.yaml` via Testcontainers `ComposeContainer` with four per-run `SecureRandom` **Ephemeral Credential** values (without dummy tables or declarative schema-ACL tests) and verifying structural boundaries across all nine modules via ArchUnit.

#### Scenario: Gradle check executes Cucumber end-to-end healthcheck scenarios against Compose
- **GIVEN** Docker is available on the host executing the build
- **WHEN** `./gradlew :integration:check` (or `./gradlew check`) executes
- **THEN** Testcontainers generates four distinct per-run **Ephemeral Credential** values, starts the `compose.yaml` stack (`haproxy`, `server` with pre-launch `:migration`, `database`), and Cucumber verifies healthy `200` across dual-pool `SELECT 1`, migration credential scrubbing from `:server`'s PID 1 environment, PostgreSQL 19+ and PostGIS availability, fail-closed Compose password interpolation, internal-only port bindings, database outage `500` with healthy `:8081` liveness and `200` recovery, unhealthy-server `500`, unreachable-server `500`, OpenAPI wire conformance, and `/actuator/*` edge denial

#### Scenario: ArchUnit enforces module DAG, configuration isolation, and Testcontainers containment
- **GIVEN** the compiled classes across all **Tayt** Java modules (`:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:integration`)
- **WHEN** the `:integration` ArchUnit suite runs during `./gradlew check`
- **THEN** it verifies **Package-to-Module Parity** (`org.larpconnect.tayt.<module>`), zero package or module cycles, `:migration` independence from `org.springframework..`, `:api`, `:database`, and `:server`, `:api` and `:database` mutual independence beneath `:server`, at most one explicit `@Configuration(proxyBeanMethods = false)` **Module Configuration** per library module with no sibling `@Import`, `:integration` containing only Cucumber and ArchUnit tests, and zero `org.testcontainers..` usages outside `:integration`

# database-infrastructure Specification

## Purpose
Defines the multi-architecture PostgreSQL 19 and PostGIS container runtime, fail-closed database credential hygiene, the explicit `:database` **Module Configuration** (`SELECT 1` JDBC health probe), and readiness-scoped database health evaluation without **Liveness Probe** restart coupling for **Tayt**.

## Requirements

### Requirement: Multi-architecture PostgreSQL 19 and PostGIS container runtime
The repository SHALL define a multi-architecture `docker/database/` image on PostgreSQL `19` (`postgres:19.0-trixie`) with PostGIS `3.7` (`postgresql-19-postgis-3`) auto-enabled via `/docker-entrypoint-initdb.d/`, wired into `compose.yaml` as an internal-only `database` service mounted at `/var/lib/postgresql` and requiring `TAYT_DATABASE_PASSWORD` with no fallback default.

#### Scenario: Database container initializes PostgreSQL 19+ with PostGIS enabled
- **GIVEN** the `compose.yaml` stack starts with a runtime `TAYT_DATABASE_PASSWORD` **Ephemeral Credential**
- **WHEN** the `database` service completes initialization and accepts connections on the internal Compose network
- **THEN** the running engine reports PostgreSQL major version `19` or higher and `SELECT PostGIS_Version()` succeeds against the initialized application database

#### Scenario: Compose configuration fails closed when TAYT_DATABASE_PASSWORD is missing
- **GIVEN** `TAYT_DATABASE_PASSWORD` is unset or empty in the invoking environment
- **WHEN** `docker compose config` or `docker compose up` evaluates `compose.yaml`
- **THEN** Compose interpolation fails immediately rather than falling back to a default or hardcoded password

#### Scenario: Database service publishes no host-reachable ports
- **GIVEN** the `compose.yaml` stack is running with `haproxy`, `server`, and `database`
- **WHEN** container port bindings are inspected
- **THEN** `database` listens on port `5432` exclusively inside the internal network and publishes zero ports to the host

### Requirement: Explicit `:database` Module Configuration and SELECT 1 JDBC health probe
The `:database` library module (`org.larpconnect.tayt.database`) SHALL expose a single `@Configuration(proxyBeanMethods = false)` **Module Configuration** (`DatabaseModuleConfiguration`) imported by `:server`'s **Module Composition Root**, registering an **IOSP-Lite** and **Pure Factory Isolation** JDBC health indicator executing `SELECT 1` alongside lazy, non-fatal datasource startup.

#### Scenario: Healthy database probe reports UP when SELECT 1 succeeds
- **GIVEN** `DatabaseModuleConfiguration` is active and the configured `DataSource` executes `SELECT 1` returning `1`
- **WHEN** the `:database` health indicator is evaluated
- **THEN** the indicator reports status `UP`

#### Scenario: Unreachable or anomalous database probe outcome reports DOWN
- **GIVEN** `DatabaseModuleConfiguration` is active and executing `SELECT 1` throws a SQL/connectivity error or returns an unexpected result
- **WHEN** the `:database` health indicator is evaluated
- **THEN** the indicator reports status `DOWN` without throwing an uncaught exception to callers

#### Scenario: Server starts cleanly when PostgreSQL is not yet accepting connections
- **GIVEN** `:server` starts with `spring.datasource.connection-fetch=lazy` and `spring.datasource.hikari.initialization-fail-timeout=-1` while PostgreSQL is temporarily unavailable
- **WHEN** the Spring application context refreshes
- **THEN** `:server` completes startup without aborting process initialization and reports HTTP `500` `{"status": "DOWN"}` on `GET /healthz` until `SELECT 1` succeeds

### Requirement: Readiness-scoped database health evaluation without liveness restart coupling
The `:server` application SHALL disable duplicate auto-configured `db` health checks (`management.health.db.enabled=false`) and include the `:database` `SELECT 1` health contributor in public `GET /healthz` and `:8081/actuator/health/readiness` (**Readiness Probe**) while excluding it from `:8081/actuator/health/liveness` (**Liveness Probe**) on the **Internal Management Port**.

#### Scenario: Live database outage turns /healthz to 500 DOWN and readiness to 503 while liveness stays 200
- **GIVEN** the Compose stack is healthy and returning HTTP `200` `{"status": "UP"}` on `GET /healthz`
- **WHEN** the `database` container stops while `haproxy` and `server` remain running
- **THEN** `GET /healthz` through the **Front Door Proxy** returns HTTP `500` with `Content-Type: application/json` and exact body `{"status": "DOWN"}` conforming to `openapi.json`, `:8081/actuator/health/readiness` returns HTTP `503`, and `:8081/actuator/health/liveness` continues returning HTTP `200`

#### Scenario: Restarting the database restores 200 UP on /healthz and 200 on readiness automatically
- **GIVEN** `server` is reporting HTTP `500` `{"status": "DOWN"}` because the `database` container was stopped
- **WHEN** the `database` container starts again and begins accepting `SELECT 1` queries
- **THEN** `GET /healthz` through the **Front Door Proxy** automatically recovers to HTTP `200` with `Content-Type: application/json` and body `{"status": "UP"}` conforming to `openapi.json`, and `:8081/actuator/health/readiness` recovers to HTTP `200`

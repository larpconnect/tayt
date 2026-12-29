## MODIFIED Requirements

### Requirement: Explicit `:database` Module Configuration, dual runtime DataSource pools, and dual SELECT 1 JDBC health probe
The `:database` module (`org.larpconnect.tayt.database`) SHALL expose one `@Configuration(proxyBeanMethods = false)` **Module Configuration** (`DatabaseModuleConfiguration`) imported by `:server`, binding `tayt.database.*` (`Duration` timeouts, zero `@Value`) via `@EnableConfigurationProperties` `record`s and wiring `@Primary` `tayt_user` and `@AdminDatabase` `tayt_admin` lazy `DataSource` and `JdbcClient` beans plus a dual-pool `SELECT 1` health indicator.

#### Scenario: Healthy database probe reports UP when SELECT 1 succeeds
- **GIVEN** `DatabaseModuleConfiguration` is active with `tayt.database.*` bound via `@EnableConfigurationProperties` and both the primary `tayt_user` `DataSource` pool and the secondary `tayt_admin` `DataSource` pool execute `SELECT 1` returning `1`
- **WHEN** the `:database` health indicator is evaluated
- **THEN** the indicator reports status `UP`

#### Scenario: Unreachable or anomalous database probe outcome reports DOWN
- **GIVEN** `DatabaseModuleConfiguration` is active and executing `SELECT 1` throws a SQL/connectivity error or returns an unexpected result on either the `tayt_user` pool or the `tayt_admin` pool
- **WHEN** the `:database` health indicator is evaluated
- **THEN** the indicator reports status `DOWN` without leaking SQL details or throwing an uncaught exception to callers

#### Scenario: Server starts cleanly when PostgreSQL is not yet accepting connections
- **GIVEN** `:server` starts with both `tayt_user` and `tayt_admin` pools wrapped in `LazyConnectionDataSourceProxy` and `tayt.database.hikari.initialization-fail-timeout-ms` set to `-1` while PostgreSQL is temporarily unavailable
- **WHEN** the Spring application context refreshes
- **THEN** `:server` completes startup without aborting process initialization and reports HTTP `500` `{"status": "DOWN"}` on `GET /healthz` until `SELECT 1` succeeds on both pools

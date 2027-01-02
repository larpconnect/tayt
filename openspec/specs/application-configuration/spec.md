# application-configuration Specification

## Purpose
Defines `:server`'s layered Spring Boot `4.2` YAML and `/run/secrets/tayt/` `configtree` external configuration model, normalized `tayt.*` property schema, explicit module-scoped `@EnableConfigurationProperties` Java 25 `record` binding without `@Value` or scanning, and fail-closed startup validation for **Tayt** (**Skein**).

## Requirements

### Requirement: Layered Spring Boot YAML and configtree external configuration in `:server`
The `:server` **Module Composition Root** SHALL replace `application.properties` with `server/src/main/resources/application.yaml` (with zero manual `${TAYT_...}` bridges) importing `optional:file:${TAYT_CONFIG_FILE:/etc/tayt/tayt.yaml}` and `optional:configtree:${TAYT_SECRETS_DIR:/run/secrets/tayt}/`, failing closed when explicit override paths are missing or migration/superuser keys appear.

#### Scenario: Server starts cleanly on classpath application.yaml defaults when external files are absent
- **GIVEN** neither `/etc/tayt/tayt.yaml` nor `/run/secrets/tayt/` exists on disk, `TAYT_CONFIG_FILE` and `TAYT_SECRETS_DIR` are unset, and no optional `TAYT_*` overrides are set beyond runtime database role passwords
- **WHEN** `:server` refreshes its Spring `ApplicationContext`
- **THEN** `:server` completes startup without missing-file errors, binds classpath defaults from `application.yaml` (`tayt.public-base-url` equal to `http://localhost:8080`, Google OIDC disabled, ECS console logging active, and OTLP network export disabled), and serves `GET /api/auth/session` reporting `"authenticated": false` and `"googleLoginEnabled": false`

#### Scenario: External YAML file, configtree secret files, and relaxed environment overrides compose in precedence order
- **GIVEN** an external YAML file at `TAYT_CONFIG_FILE` (or `/etc/tayt/tayt.yaml`) sets `tayt.public-base-url`, `tayt.auth.google.client-id`, and `tayt.auth.google.issuer-uri`, a secret-tree directory at `TAYT_SECRETS_DIR` (or `/run/secrets/tayt/`) provides `tayt.auth.google.client-secret` (and/or database role passwords) as individual secret files, and an optional `TAYT_*` environment variable or `--tayt.*` CLI flag overrides a key defined in the YAML file
- **WHEN** `:server` binds its configuration at startup
- **THEN** external YAML values override `classpath:application.yaml` defaults, `configtree` secret-file values override external YAML values, and relaxed-binding environment/CLI values override file-backed values without requiring `${TAYT_...}` placeholders in `application.yaml`

#### Scenario: Runtime YAML configuration excludes migration DDL credentials and fails closed on misplaced paths or keys
- **GIVEN** the `server` container runs pre-launch `:migration` using `TAYT_DATABASE_MIGRATION_PASSWORD` before `docker/server/entrypoint.sh` unsets `TAYT_DATABASE_MIGRATION_*` and `exec`s `:server`
- **WHEN** `application.yaml` and mounted `/etc/tayt/tayt.yaml` runtime configuration are loaded by `:server`
- **THEN** `tayt.database.*` binds only runtime `tayt_user` and `tayt_admin` credentials and exposes no `migration` or `superuser` credential properties in `:server`, and `:server` fails closed at startup if any migration/superuser key is present in Spring's `Environment` or if an explicitly configured `TAYT_CONFIG_FILE`/`TAYT_SECRETS_DIR` path is missing or unreadable

### Requirement: Explicit module-scoped `@ConfigurationProperties` record binding without `@Value` or scanning
Each Spring-wired module (`:api`, `:database`, and `:server`) SHALL bind its normalized `tayt.*` subtree (`tayt.public-base-url`, `tayt.auth.*`, `tayt.database.*`, `tayt.health.*`, `tayt.profile.*`, `tayt.admin.*`, and `tayt.studios.*`) into `@NullMarked` immutable `@ConfigurationProperties` Java 25 `record`s via explicit `@EnableConfigurationProperties` (forbidding `@Value` and `@ConfigurationPropertiesScan`), projecting validated `*Settings` `record`s with redacted `toString()`.

#### Scenario: Library Module Configurations bind typed settings in standalone slice contexts without booting `:server`
- **GIVEN** a standalone `@WebMvcTest` or module context loads `ApiModuleConfiguration` or `DatabaseModuleConfiguration` directly without `ServerApplication`
- **WHEN** the module context refreshes with default or test-overridden `tayt.*` properties (including `tayt.public-base-url` and `Duration`-typed `tayt.database.*` timeouts such as `2s` or `PT2S`)
- **THEN** explicit `@EnableConfigurationProperties` registration on that **Module Configuration** binds the module's `@ConfigurationProperties` `record` and produces validated `AuthHttpSettings` or `DatabaseConnectionSettings` beans without `@ConfigurationPropertiesScan` or `@Value`

#### Scenario: Invalid YAML duration, pool size, cookie name, or public base URL fails fast at startup without leaking secrets
- **GIVEN** `application.yaml`, `/etc/tayt/tayt.yaml`, `/run/secrets/tayt/`, or a `TAYT_*` override supplies an invalid setting (such as a non-HTTP(S), blank, or path-bearing `tayt.public-base-url`, a zero or negative `tayt.database.query-timeout`, a non-positive pool size, an unknown leaf key, an invalid RFC 6265 cookie name, a malformed email in `tayt.admin.bootstrap-emails`, an unknown `tayt.studios.registration.mode` outside `ADMIN_ONLY` / `INVITE_ONLY` / `ADMIN_APPROVAL` / `SELF_SERVE`, an out-of-range `tayt.studios.registration.invite-ttl` outside `1m..90d`, a non-positive `tayt.studios.registration.max-owned-studios-per-user`, `tayt.studios.registration.max-open-requests-per-user`, `tayt.studios.max-concurrency`, `tayt.studios.create.max-concurrency`, `tayt.studios.invites.max-concurrency`, `tayt.studios.invites.inspect.max-concurrency`, or `tayt.studios.requests.max-concurrency`, or a combined sum `create + invites + invites.inspect + requests >= tayt.auth.admin.max-concurrency`) alongside non-blank database and OAuth secrets
- **WHEN** `:server` (or the owning **Module Configuration**) attempts to bind and instantiate its settings beans
- **THEN** context refresh fails closed immediately with a configuration binding/validation exception identifying the invalid setting without echoing secrets, and every `*Properties#toString()` and `*Settings#toString()` representation redacts database passwords and OAuth client secrets as `[REDACTED]`

#### Scenario: Default application.yaml binds fail-closed ADMIN_ONLY Studio registration and empty Instance Admin bootstrap emails
- **GIVEN** `:server` starts with `classpath:application.yaml` defaults and no `tayt.admin.*` or `tayt.studios.*` overrides
- **WHEN** `ServerApplication` binds `DatabaseProperties` (`tayt.database`), `AdminProperties` (`tayt.admin`), and `StudioProperties` (`tayt.studios`)
- **THEN** `tayt.database.admin.max-pool-size` defaults to `6`, `tayt.auth.admin.max-concurrency` defaults to `5`, `tayt.admin.bootstrap-emails` defaults to an empty immutable set, `tayt.studios.registration.mode` defaults to `ADMIN_ONLY` (while accepting all four modes: `ADMIN_ONLY`, `INVITE_ONLY`, `ADMIN_APPROVAL`, and `SELF_SERVE`), `tayt.studios.registration.max-owned-studios-per-user` defaults to `3`, `tayt.studios.registration.max-open-requests-per-user` defaults to `1`, `tayt.studios.registration.invite-ttl` defaults to `7d` (`PT168H`), `tayt.studios.max-concurrency` defaults to `3` (shared across `GET /api/v1/studios*` and `GET /api/v1/studioRequests?mine=true` reads on `@Primary` `tayt_user`), and `tayt.studios.create.max-concurrency`, `tayt.studios.invites.max-concurrency`, `tayt.studios.invites.inspect.max-concurrency`, and `tayt.studios.requests.max-concurrency` each default to `1` (enforced with their combined sum `1 + 1 + 1 + 1 = 4` strictly below `tayt.auth.admin.max-concurrency` defaulting to `5`, reserving `@AdminDatabase` headroom for session lookups, logins, and logouts)

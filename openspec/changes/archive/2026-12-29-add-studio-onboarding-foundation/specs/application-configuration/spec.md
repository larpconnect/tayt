## MODIFIED Requirements

### Requirement: Explicit module-scoped `@ConfigurationProperties` record binding without `@Value` or scanning
Each Spring-wired module (`:api`, `:database`, and `:server`) SHALL bind its normalized `tayt.*` subtree (`tayt.public-base-url`, `tayt.auth.*`, `tayt.database.*`, `tayt.health.*`, `tayt.profile.*`, `tayt.admin.*`, and `tayt.studios.*`) into `@NullMarked` immutable `@ConfigurationProperties` Java 25 `record`s via explicit `@EnableConfigurationProperties` (forbidding `@Value` and `@ConfigurationPropertiesScan`), projecting validated `*Settings` `record`s with redacted `toString()`.

#### Scenario: Library Module Configurations bind typed settings in standalone slice contexts without booting `:server`
- **GIVEN** a standalone `@WebMvcTest` or module context loads `ApiModuleConfiguration` or `DatabaseModuleConfiguration` directly without `ServerApplication`
- **WHEN** the module context refreshes with default or test-overridden `tayt.*` properties (including `tayt.public-base-url` and `Duration`-typed `tayt.database.*` timeouts such as `2s` or `PT2S`)
- **THEN** explicit `@EnableConfigurationProperties` registration on that **Module Configuration** binds the module's `@ConfigurationProperties` `record` and produces validated `AuthHttpSettings` or `DatabaseConnectionSettings` beans without `@ConfigurationPropertiesScan` or `@Value`

#### Scenario: Invalid YAML duration, pool size, cookie name, or public base URL fails fast at startup without leaking secrets
- **GIVEN** `application.yaml`, `/etc/tayt/tayt.yaml`, `/run/secrets/tayt/`, or a `TAYT_*` override supplies an invalid setting (such as a non-HTTP(S), blank, or path-bearing `tayt.public-base-url`, a zero or negative `tayt.database.query-timeout`, a non-positive pool size, an unknown leaf key, an invalid RFC 6265 cookie name, a malformed email in `tayt.admin.bootstrap-emails`, an unknown or unimplemented `tayt.studios.registration.mode`, or a non-positive `tayt.studios.registration.max-owned-studios-per-user`, `tayt.studios.max-concurrency`, or `tayt.studios.create.max-concurrency`) alongside non-blank database and OAuth secrets
- **WHEN** `:server` (or the owning **Module Configuration**) attempts to bind and instantiate its settings beans
- **THEN** context refresh fails closed immediately with a configuration binding/validation exception identifying the invalid setting without echoing secrets, and every `*Properties#toString()` and `*Settings#toString()` representation redacts database passwords and OAuth client secrets as `[REDACTED]`

#### Scenario: Default application.yaml binds fail-closed ADMIN_ONLY Studio registration and empty Instance Admin bootstrap emails
- **GIVEN** `:server` starts with `classpath:application.yaml` defaults and no `tayt.admin.*` or `tayt.studios.*` overrides
- **WHEN** `ServerApplication` binds `AdminProperties` (`tayt.admin`) and `StudioProperties` (`tayt.studios`)
- **THEN** `tayt.admin.bootstrap-emails` defaults to an empty immutable set, `tayt.studios.registration.mode` defaults to `ADMIN_ONLY`, `tayt.studios.registration.max-owned-studios-per-user` defaults to `3`, `tayt.studios.max-concurrency` defaults to `3` (shared across `GET /api/v1/studios*` reads on `@Primary` `tayt_user`), and `tayt.studios.create.max-concurrency` defaults to `2` (strictly below `tayt.auth.admin.max-concurrency`, reserving `@AdminDatabase` headroom for session lookups, logins, and logouts)

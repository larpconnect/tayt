---
title: Tayt (Skein)
description: Project overview, quickstart, and local development guide for Tayt (published as Skein), a community event platform for larp Studios and participatory arts groups.
---

# Tayt

[![CI](https://github.com/larpconnect/tayt/actions/workflows/ci.yml/badge.svg)](https://github.com/larpconnect/tayt/actions/workflows/ci.yml)

Tayt (published as Skein) is a multi-tenant community platform for live-action role-playing (larp) Studios and participatory arts groups, such as improv troupes, murder mystery hosts, and interactive theatre groups. It helps Organizers create spaces, run Events, coordinate Participants, and manage day-of operations with a focus on privacy and safety. This repository holds the source code, local Docker Compose stack, and automated verification suite for the platform. Tayt is currently in pre-alpha development and is not ready for production use.

## Installing / Getting started

You need Java 25 (or Gradle's automatic toolchain download) and Docker with Docker Compose. The repository includes the `./gradlew` wrapper, and Gradle downloads Node.js automatically for `:frontend`.

The local stack uses [compose.yaml](compose.yaml) to start its containers on a private network: the `haproxy` Front Door Proxy, the `frontend` Static Web Tier, the `server` application, and the `database` PostgreSQL with PostGIS container.

```mermaid
flowchart TD
    Browser["Browser"] --> Proxy["Front Door Proxy (haproxy)"]
    Proxy --> Frontend["Static Web Tier (frontend)"]
    Proxy --> Server["Server (server)"]
    Server --> DB[("PostgreSQL + PostGIS (database)")]
```

### Initial configuration

Generate and export Ephemeral Credential database passwords before starting the stack. [compose.yaml](compose.yaml) fails closed if any required password variable is unset or empty, and it contains no fallback passwords.

```shell
export TAYT_DATABASE_SUPERUSER_PASSWORD="$(openssl rand -base64 32)"
export TAYT_DATABASE_MIGRATION_PASSWORD="$(openssl rand -base64 32)"
export TAYT_DATABASE_ADMIN_PASSWORD="$(openssl rand -base64 32)"
export TAYT_DATABASE_USER_PASSWORD="$(openssl rand -base64 32)"

docker compose up --build
```

When `server` starts, it runs database migrations from `:migration` first, clears the migration credentials from its environment, and then starts `:server`. Once the containers are healthy, open the Skein web App in a browser at `http://localhost:8080` (or the URL configured in `tayt.public-base-url`).

You will see the welcome view while signed out. To enable Google OIDC sign-in, bootstrap Instance Admins (`tayt.admin.bootstrap-emails`), configure Studio registration (`tayt.studios.registration.*`), or customize `tayt.public-base-url`, mount an external `/etc/tayt/tayt.yaml` file and `/run/secrets/tayt/` directory as described under [Configuration](#configuration). When Google OIDC credentials are configured, signing in takes a new User through first-time onboarding (display name, pronouns, and optional background) and then opens the workspace where they can view and edit their Profile, create or view Studios, or sign out.

Instance Admins can also mint single-use Studio magic-link invites in the workspace and share `<origin>/#invite=<token>` out of band (Tayt does not send outbound email or integrate with SMTP). When a recipient opens a magic link (such as `http://localhost:8080/#invite=<token>`), the Skein web App stores the token in tab-scoped browser `sessionStorage` and immediately scrubs the URL fragment with `history.replaceState` before any HTTP or Google OIDC redirect traffic. After sign-in and first-time onboarding, the workspace inspects the pending invite and unlocks Studio creation when the token is usable.

Stop and remove the local stack when you are done:

```shell
docker compose down
```

## Developing

Clone the repository and run the full verification suite to confirm your local environment works:

```shell
gh repo clone larpconnect/tayt
cd tayt
./gradlew check build
```

This command downloads any missing toolchains, checks code formatting and static analysis rules, validates the OpenAPI contract, runs unit tests with coverage gates, verifies `:frontend`, and runs `:integration` acceptance tests using Docker.

### Project layout

Tayt uses a multi-module Gradle build with shared Convention Plugins in `build-logic` and centralized versions in [gradle/libs.versions.toml](gradle/libs.versions.toml).

| Module | Role |
| --- | --- |
| `:parent` | Java Platform that imports external BOMs and constrains third-party versions. |
| `:bom` | Java Platform that constrains internal Java module versions. |
| `:test` | Shared unit-test libraries and plain-text test logging configuration. |
| `:common` | Shared core utilities, typed identifiers, and token helpers. |
| `:api` | OpenAPI contract, HTTP controllers, request guards, and wire-parity checks. |
| `:database` | Role-isolated PostgreSQL access, row-level security transactions, and JDBC repositories. |
| `:migration` | Standalone Flyway CLI that applies SQL schema migrations before `:server` starts. |
| `:server` | Spring Boot application serving `/healthz`, `/api/auth/*`, and `/api/v1/*`, plus operational probes on an Internal Management Port. |
| `:frontend` | SolidJS and TypeScript web App shell built with Vite and TailwindCSS. |
| `:integration` | ArchUnit boundary checks and Cucumber acceptance tests running against Docker Compose. |

### Verifying endpoints and logs

While the local stack is running, you can inspect health, authentication, Profile, Studio, and Studio invite endpoints through the Front Door Proxy. `GET /api/v1/studios` lists Studios (with optional `mine=true`, `pageSize`, and `pageToken` query parameters), and `GET /api/v1/studios/{studio}` accepts either a Studio's UUIDv4 `public_id` or its `[a-z]` non-UUID kebab-case Alias. For invite-based onboarding, Instance Admins can mint a single-use invite with `POST /api/v1/studioInvites` (returning HTTP `201` with `Location` and a one-time `inviteToken`, while storing only its `SHA-256` digest), list paginated invite audit records with `GET /api/v1/studioInvites` (supporting `pageSize` from `1` to `100` with a default of `20` and `pageToken`, ordered newest first, and never returning raw tokens or hashes), and idempotently revoke an unredeemed invite with `POST /api/v1/studioInvites/{studioInvite}:revoke` (returning HTTP `200`, or HTTP `409` if already redeemed). Any authenticated User can preflight-check a token without exposing restricted emails or admin labels via `POST /api/v1/studioInvites:inspect`, which returns a non-PII `status` (`USABLE`, `EMAIL_MISMATCH`, `EXPIRED`, `ALREADY_REDEEMED`, `REVOKED`, or `INVALID_TOKEN`). An onboarded User can supply an optional `inviteToken` on `POST /api/v1/studios` to atomically redeem an invite across `ADMIN_ONLY`, `INVITE_ONLY`, and `SELF_SERVE` modes and bypass the self-serve Studio ownership quota while counting toward future uninvited `SELF_SERVE` ownership (`inviteToken` is mutually exclusive with `ownerEmail`, and a duplicate `alias` rolls back atomically with HTTP `409` without consuming the invite).

Mutating requests (`POST /api/auth/logout`, `PATCH /api/v1/users/{user}/profile`, `POST /api/v1/users/{user}:completeOnboarding`, `POST /api/v1/studios`, `POST /api/v1/studioInvites`, `POST /api/v1/studioInvites:inspect`, and `POST /api/v1/studioInvites/{studioInvite}:revoke`) require the `XSRF-TOKEN` cookie from `GET /api/auth/session` echoed in the `X-XSRF-TOKEN` header alongside a same-origin `Origin` header. Mutating `/api/v1/*` requests also require `Content-Type: application/json` (send `{}` for `:revoke`).

```shell
# Public endpoints
curl -i http://localhost:8080/healthz
curl -i http://localhost:8080/api/auth/session

# Authenticated Profile, pronoun preset, and Studio reads (requires a tayt_session cookie)
curl -i -b "tayt_session=<session-token>" http://localhost:8080/api/v1/users/me/profile
curl -i -b "tayt_session=<session-token>" http://localhost:8080/api/v1/pronounPresets
curl -i -b "tayt_session=<session-token>" "http://localhost:8080/api/v1/studios?mine=true"
curl -i -b "tayt_session=<session-token>" http://localhost:8080/api/v1/studios/<public-id-or-alias>

# Authenticated Studio creation (add "inviteToken":"<invite-token>" to redeem a magic-link invite)
curl -i -X POST \
  -H "Content-Type: application/json" \
  -H "Origin: http://localhost:8080" \
  -H "X-XSRF-TOKEN: <xsrf-token>" \
  -b "tayt_session=<session-token>; XSRF-TOKEN=<xsrf-token>" \
  -d '{"displayName":"Emerald Troupe","alias":"emerald-troupe"}' \
  http://localhost:8080/api/v1/studios

# Instance Admin Studio invite management (mint, list, and revoke)
curl -i -X POST \
  -H "Content-Type: application/json" \
  -H "Origin: http://localhost:8080" \
  -H "X-XSRF-TOKEN: <xsrf-token>" \
  -b "tayt_session=<session-token>; XSRF-TOKEN=<xsrf-token>" \
  -d '{"restrictedEmail":"director@example.org","label":"For Emerald Troupe"}' \
  http://localhost:8080/api/v1/studioInvites

curl -i -b "tayt_session=<session-token>" "http://localhost:8080/api/v1/studioInvites?pageSize=20"

curl -i -X POST \
  -H "Content-Type: application/json" \
  -H "Origin: http://localhost:8080" \
  -H "X-XSRF-TOKEN: <xsrf-token>" \
  -b "tayt_session=<session-token>; XSRF-TOKEN=<xsrf-token>" \
  -d '{}' \
  http://localhost:8080/api/v1/studioInvites/<invite-uuidv7>:revoke

# Authenticated User non-PII invite preflight inspection
curl -i -X POST \
  -H "Content-Type: application/json" \
  -H "Origin: http://localhost:8080" \
  -H "X-XSRF-TOKEN: <xsrf-token>" \
  -b "tayt_session=<session-token>; XSRF-TOKEN=<xsrf-token>" \
  -d '{"inviteToken":"<invite-token>"}' \
  http://localhost:8080/api/v1/studioInvites:inspect

# Authenticated logout with SPA CSRF and Origin headers
curl -i -X POST \
  -H "Origin: http://localhost:8080" \
  -H "X-XSRF-TOKEN: <xsrf-token>" \
  -b "tayt_session=<session-token>; XSRF-TOKEN=<xsrf-token>" \
  http://localhost:8080/api/auth/logout
```

Every live response from `:server` includes an `X-Trace-Id` Correlation ID header. Server logs are written as single-line Elastic Common Schema (ECS) JSON to standard output, so you can match any HTTP response to its server logs with the trace identifier:

```shell
docker compose logs server | grep "<x-trace-id>"
```

## Building

Run formatting, static analysis, unit tests, frontend checks, and integration tests across all modules:

```shell
./gradlew check
```

Build and verify every module (equivalent to CI):

```shell
./gradlew check build
```

Auto-format Java sources, frontend files, and Gradle build scripts:

```shell
./gradlew spotlessApply
```

Verify, build, or format only the `:frontend` web bundle:

```shell
./gradlew :frontend:check
./gradlew :frontend:build
./gradlew :frontend:spotlessApply
```

Package or run the standalone `:migration` CLI and `:server` application locally (using the database variables listed under [Configuration](#configuration)):

```shell
./gradlew :migration:installDist
./gradlew :migration:run

./gradlew :server:installDist
./gradlew :server:run
```

## Features

In its current pre-alpha state, Tayt includes:

- A Docker Compose local serving stack (`haproxy`, `frontend`, `server`, and `database`) with split routing and automatic database migrations.
- Optional Google OIDC sign-in with database-backed sessions and SPA CSRF protection.
- First-time User onboarding, curated pronoun presets, and Profile editing through the Skein web App and `/api/v1/*`.
- YAML-bootstrapped Instance Admins, configurable Studio onboarding (`ADMIN_ONLY`, `INVITE_ONLY`, or `SELF_SERVE`), and single-use magic-link Studio invites (`<origin>/#invite=<token>`) through the Skein web App, `/api/v1/studios`, and `/api/v1/studioInvites*`.
- Structured ECS JSON server logging paired with `X-Trace-Id` Correlation ID response headers.

Planned capabilities for 1.0 include public Event discovery, structured Intake Forms, Registration and waitlist management, volunteer Shift coordination, Packet delivery, and an offline-capable web App for Schedules and Venue maps. See [DESIGN.md](DESIGN.md) for the full vision and roadmap.

## Configuration

`:server` loads runtime configuration in layers (later layers override earlier ones):

1. Packaged defaults in [server/src/main/resources/application.yaml](server/src/main/resources/application.yaml).
2. Optional external YAML file at `/etc/tayt/tayt.yaml` (or the path set in `TAYT_CONFIG_FILE`).
3. Optional file-backed secrets in `/run/secrets/tayt/` (or the directory set in `TAYT_SECRETS_DIR`) loaded via Spring Boot `configtree` (each filename matches a property key, such as `tayt.auth.google.client-secret`, `tayt.database.admin.password`, or `tayt.database.user.password`). Using a Tayt-scoped subdirectory isolates application secrets from shared platform mounts such as Kubernetes `/run/secrets/kubernetes.io/serviceaccount`.
4. Standard Spring Boot relaxed-binding environment variables (`TAYT_*`) and CLI flags (`--tayt.*`). Never pass secrets on the command line (`--tayt.*`), as CLI arguments are visible in process listings (`/proc/<pid>/cmdline`).

When `TAYT_CONFIG_FILE` or `TAYT_SECRETS_DIR` is explicitly set, `:server` fails closed at startup if the configured path is missing or unreadable. When left unset, absent `/etc/tayt/tayt.yaml` and `/run/secrets/tayt/` paths fall back cleanly to packaged defaults.

[compose.yaml](compose.yaml) requires four fail-closed PostgreSQL Ephemeral Credential password variables (`TAYT_DATABASE_SUPERUSER_PASSWORD` is isolated to `database`, and `TAYT_DATABASE_MIGRATION_PASSWORD` is scrubbed by `docker/server/entrypoint.sh` after `:migration` finishes so `:server` never holds DDL credentials):

| Variable | Required | Default | Purpose |
| --- | --- | --- | --- |
| `TAYT_DATABASE_SUPERUSER_PASSWORD` | Yes (Compose) | None | PostgreSQL superuser password used only by `database`. |
| `TAYT_DATABASE_MIGRATION_PASSWORD` | Yes (Compose, `:migration`) | None | Password for the `tayt` role used by `:migration`. |
| `TAYT_DATABASE_ADMIN_PASSWORD` | Yes (Compose, `:server`) | None | Password for the `tayt_admin` role used by `:server`. |
| `TAYT_DATABASE_USER_PASSWORD` | Yes (Compose, `:server`) | None | Password for the `tayt_user` role used by `:server`. |
| `TAYT_HTTP_PORT` | No | `8080` | Host port mapped to the `haproxy` Front Door Proxy. |
| `TAYT_DATABASE_NAME` | No | `tayt` | PostgreSQL database name (`[a-zA-Z0-9_]+`) in [compose.yaml](compose.yaml). |
| `TAYT_DATABASE_URL` | No | `jdbc:postgresql://localhost:5432/tayt` | PostgreSQL JDBC URL for standalone `:migration` and `:server` runs (append `?sslmode=verify-full` for remote hosts; never embed credentials in the URL). |
| `TAYT_CONFIG_FILE` | No | `/etc/tayt/tayt.yaml` | External YAML configuration file path imported by `:server` (fails closed when explicitly set to a missing path). |
| `TAYT_SECRETS_DIR` | No | `/run/secrets/tayt` | Spring Boot `configtree` secret directory imported by `:server` (fails closed when explicitly set to a missing path). |

Instance Admin bootstrapping and Studio registration are configured through YAML (or relaxed-binding `TAYT_*` environment variables):

| Property | Default | Purpose |
| --- | --- | --- |
| `tayt.admin.bootstrap-emails` | `[]` | Verified User email addresses granted Instance Admin privileges at startup and Google OIDC sign-in. |
| `tayt.studios.registration.mode` | `ADMIN_ONLY` | Studio creation policy: `ADMIN_ONLY` (Instance Admins only, plus valid invite redemptions), `INVITE_ONLY` (Instance Admins or onboarded Users redeeming a single-use invite), or `SELF_SERVE` (onboarded Users within quota, plus valid invite redemptions). |
| `tayt.studios.registration.max-owned-studios-per-user` | `3` | Maximum Studios a non-Instance Admin User may own during uninvited `SELF_SERVE` creation (bypassed when redeeming an invite, though redeemed Studios still count toward future uninvited ownership). |
| `tayt.studios.registration.invite-ttl` | `7d` | Lifetime for newly minted Studio magic-link invites, bounded between `1m` and `90d`. |
| `tayt.studios.max-concurrency` | `3` | Maximum concurrent Studio read requests (`GET /api/v1/studios*`), shared across the `tayt_user` pool. |
| `tayt.studios.create.max-concurrency` | `1` | Maximum concurrent Studio creation requests (`POST /api/v1/studios`), failing closed with HTTP `503` on saturation. Must be at least `1`, and the combined sum of `tayt.studios.create.max-concurrency`, `tayt.studios.invites.max-concurrency`, and `tayt.studios.invites.inspect.max-concurrency` must stay strictly below `tayt.auth.admin.max-concurrency` (default `4`, so `1 + 1 + 1 = 3 < 4`) to reserve `tayt_admin` headroom for session lookups, logins, and logouts. |
| `tayt.studios.invites.max-concurrency` | `1` | Maximum concurrent Instance Admin Studio invite management requests (`POST /api/v1/studioInvites`, `GET /api/v1/studioInvites`, and `POST /api/v1/studioInvites/{studioInvite}:revoke`), failing closed with HTTP `503` on saturation. Counted toward the combined sum strictly below `tayt.auth.admin.max-concurrency`. |
| `tayt.studios.invites.inspect.max-concurrency` | `1` | Maximum concurrent user-facing invite preflight requests (`POST /api/v1/studioInvites:inspect`), isolated from Instance Admin invite management and failing closed with HTTP `503` on saturation. Counted toward the combined sum strictly below `tayt.auth.admin.max-concurrency`. |

`tayt.admin.bootstrap-emails` is additive-only (`ON CONFLICT DO NOTHING`), so removing an email from configuration does not revoke an existing grant. To revoke an Instance Admin grant, remove the address from configuration and delete the user's row from `tayt_admin.instance_admins`. Studio invite audit rows reference Users and Studios with `ON DELETE RESTRICT`, preserving invite redemption and revocation history rather than cascading deletes.

To enable live Google sign-in or customize instance settings in Docker Compose, create a local `tayt.yaml` file and secret files (written without trailing newlines for database passwords using `printf '%s' "$SECRET" > secrets/tayt.database.user.password`, and owned with restrictive `0400` permissions for the `server` image's pinned `10001:10001` non-root UID/GID) and mount them via a `compose.override.yaml`:

```yaml
# Example /etc/tayt/tayt.yaml
tayt:
  public-base-url: "http://localhost:8080"
  auth:
    google:
      client-id: "<your-google-client-id>"
      issuer-uri: "https://accounts.google.com"
  admin:
    bootstrap-emails:
      - "ops@example.org"
  studios:
    registration:
      mode: "ADMIN_ONLY" # or "INVITE_ONLY" or "SELF_SERVE"
      max-owned-studios-per-user: 3
      invite-ttl: "7d"
    max-concurrency: 3
    create:
      max-concurrency: 1
    invites:
      max-concurrency: 1
      inspect:
        max-concurrency: 1
```

```yaml
# Example compose.override.yaml
services:
  server:
    configs:
      - source: tayt_yaml
        target: /etc/tayt/tayt.yaml
        uid: "10001"
        gid: "10001"
        mode: 0400
    secrets:
      - source: google_client_secret
        target: /run/secrets/tayt/tayt.auth.google.client-secret
        uid: "10001"
        gid: "10001"
        mode: 0400

configs:
  tayt_yaml:
    file: ./tayt.yaml

secrets:
  google_client_secret:
    file: ./secrets/tayt.auth.google.client-secret
```

When `tayt.auth.google.client-id` or `tayt.auth.google.client-secret` is empty, the stack still starts cleanly with Google sign-in disabled. To enable live Google sign-in, configure a Google Cloud OAuth 2.0 Web Application client with `<tayt.public-base-url>/api/auth/callback/google` as an authorized redirect URI.

In-process OpenTelemetry tracing is enabled by default, while external OTLP exporters stay disabled so local runs produce no collector errors. See [server/src/main/resources/application.yaml](server/src/main/resources/application.yaml) for standard `management.*`, `Duration`-typed `tayt.database.*` timeout, and concurrency defaults.

## Contributing

If you want to contribute, fork the repository and work on a feature branch. Pull requests are welcome. Run `./gradlew check build` before opening a pull request so formatting, static analysis, and tests pass.

Please do not open public issues for security vulnerabilities. Report them following [SECURITY.md](SECURITY.md).

This project uses [OpenSpec](https://openspec.dev) with the [intent-driven](https://intent-driven.dev/knowledge/openspec/) schema. It also provides three agents to help streamline improvements:

- `tayt-review` is a general purpose reviewer.
- `tayt-java-readability` checks to ensure that the code meets standards around readability that are hard for the static analyzers to enforce.
- `tayt-security` is a specialized reviewer that analyzes the code to detect security faults.

## Links

- Repository: https://github.com/larpconnect/tayt
- Issue tracker: https://github.com/larpconnect/tayt/issues
- [System Design](DESIGN.md)
- [Frequently Asked Questions](FAQ.md)
- [Security Policy](SECURITY.md)
- [Business Glossary](glossary/business.md)
- [Technical Glossary](glossary/technical.md)

## Licensing

This project is licensed under the Apache License, Version 2.0. See [LICENSE](LICENSE) for the full text.

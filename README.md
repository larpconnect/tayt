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

You will see the welcome view while signed out. To enable Google OIDC sign-in, bootstrap Instance Admins (`tayt.admin.bootstrap-emails`), configure Studio registration (`tayt.studios.registration.*`), or customize `tayt.public-base-url`, mount an external `/etc/tayt/tayt.yaml` file and `/run/secrets/tayt/` directory as described under [Configuration](#configuration). When Google OIDC credentials are configured, signing in takes a new User through first-time onboarding (display name, pronouns, and optional background) and then opens the workspace where they can view and edit their Profile, create or request Studios, view Studios, or sign out.

Instance Admins can also mint single-use Studio magic-link invites in the workspace and share `<origin>/#invite=<token>` out of band (Tayt does not send outbound email or integrate with SMTP). When a recipient opens a magic link (such as `http://localhost:8080/#invite=<token>`), the Skein web App stores the token in tab-scoped browser `sessionStorage` and immediately scrubs the URL fragment with `history.replaceState` before any HTTP or Google OIDC redirect traffic. After sign-in and first-time onboarding, the workspace inspects the pending invite and unlocks direct Studio creation across all four registration modes when the token is usable. When `tayt.studios.registration.mode` is `ADMIN_APPROVAL`, onboarded Users without an active invite can submit a Studio request (with an optional note to Instance Admins), track request status, or cancel a pending request, while Instance Admins review the queue to approve Studios or reject requests with separate shared and private moderation reasons.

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

While the local stack is running, you can inspect health, authentication, Profile, Studio, Studio invite, and Studio request endpoints through the Front Door Proxy. `GET /api/v1/studios` lists Studios (with optional `mine=true`, `pageSize`, and `pageToken` query parameters), and `GET /api/v1/studios/{studio}` accepts either a Studio's UUIDv4 `public_id` or its `[a-z]` non-UUID kebab-case Alias. For invite-based onboarding, Instance Admins can mint a single-use invite with `POST /api/v1/studioInvites` (returning HTTP `201` with `Location` and a one-time `inviteToken`, while storing only its `SHA-256` digest), list paginated invite audit records with `GET /api/v1/studioInvites` (supporting `pageSize` from `1` to `100` with a default of `20` and `pageToken`, ordered newest first, and never returning raw tokens or hashes), and idempotently revoke an unredeemed invite with `POST /api/v1/studioInvites/{studioInvite}:revoke` (returning HTTP `200`, or HTTP `409` if already redeemed). Any authenticated User can preflight-check a token without exposing restricted emails or admin labels via `POST /api/v1/studioInvites:inspect`, which returns a non-PII `status` (`USABLE`, `EMAIL_MISMATCH`, `EXPIRED`, `ALREADY_REDEEMED`, `REVOKED`, or `INVALID_TOKEN`). An onboarded User can supply an optional `inviteToken` on `POST /api/v1/studios` to atomically redeem an invite across all four registration modes (`ADMIN_ONLY`, `INVITE_ONLY`, `ADMIN_APPROVAL`, and `SELF_SERVE`) and bypass the self-serve Studio ownership quota while counting toward future uninvited `SELF_SERVE` and `ADMIN_APPROVAL` limits (`inviteToken` is mutually exclusive with `ownerEmail`, and a duplicate or pending-reserved `alias` rolls back atomically with HTTP `409` without consuming the invite).

For approval-gated onboarding (`ADMIN_APPROVAL`), an onboarded non-Instance Admin User within `tayt.studios.registration.max-open-requests-per-user` and combined `ownedStudioCount + openRequestCount < tayt.studios.registration.max-owned-studios-per-user` limits can submit `POST /api/v1/studioRequests` with `displayName`, `alias`, optional `description`, and optional `requestNote`. Submitting a request returns HTTP `201` with `Location` (`state: "PENDING"`) and atomically reserves the `alias` cross-table so concurrent `POST /api/v1/studios` or `POST /api/v1/studioRequests` calls for that Alias fail closed with HTTP `409`. `GET /api/v1/studioRequests` supports cursor pagination (`pageSize` from `1` to `100` with a default of `20` and `pageToken`, ordered newest first) and an optional `state` filter (`PENDING`, `APPROVED`, `REJECTED`, or `CANCELLED`). Passing `mine=true` lets any authenticated User list their own requests under `tayt_user` Row-Level Security (returning `sharedRejectionReason` and approved Studio references while omitting `privateRejectionReason` and deciding-admin attribution), whereas omitting `mine` (or passing `mine=false`) returns the Instance Admin moderation queue on `tayt_admin` (including requester identity, `requestNote`, `sharedRejectionReason`, `privateRejectionReason`, and deciding-admin attribution). The requesting User can cancel their own `PENDING` request via `POST /api/v1/studioRequests/{studioRequest}:cancel` (returning HTTP `200` and releasing the reserved Alias and open-request slot). Instance Admins can approve a `PENDING` request unconditionally via `POST /api/v1/studioRequests/{studioRequest}:approve` (returning HTTP `200`, materializing the Studio, and transferring the reserved Alias) or reject it via `POST /api/v1/studioRequests/{studioRequest}:reject` with optional requester-visible `sharedReason` and admin-only `privateReason` (returning HTTP `200` and releasing the reserved Alias).

Mutating requests (`POST /api/auth/logout`, `PATCH /api/v1/users/{user}/profile`, `POST /api/v1/users/{user}:completeOnboarding`, `POST /api/v1/studios`, `POST /api/v1/studioInvites`, `POST /api/v1/studioInvites:inspect`, `POST /api/v1/studioInvites/{studioInvite}:revoke`, `POST /api/v1/studioRequests`, `POST /api/v1/studioRequests/{studioRequest}:cancel`, `POST /api/v1/studioRequests/{studioRequest}:approve`, and `POST /api/v1/studioRequests/{studioRequest}:reject`) require the `XSRF-TOKEN` cookie from `GET /api/auth/session` echoed in the `X-XSRF-TOKEN` header alongside a same-origin `Origin` header. Mutating `/api/v1/*` requests also require `Content-Type: application/json` (send `{}` for `:revoke`, `:cancel`, `:approve`, or `:reject` without reasons).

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

# Studio approval requests in ADMIN_APPROVAL mode (submit, list own, and cancel)
curl -i -X POST \
  -H "Content-Type: application/json" \
  -H "Origin: http://localhost:8080" \
  -H "X-XSRF-TOKEN: <xsrf-token>" \
  -b "tayt_session=<session-token>; XSRF-TOKEN=<xsrf-token>" \
  -d '{"displayName":"Lantern Guild","alias":"lantern-guild","requestNote":"Monthly runs in Seattle"}' \
  http://localhost:8080/api/v1/studioRequests

curl -i -b "tayt_session=<session-token>" "http://localhost:8080/api/v1/studioRequests?mine=true"

curl -i -X POST \
  -H "Content-Type: application/json" \
  -H "Origin: http://localhost:8080" \
  -H "X-XSRF-TOKEN: <xsrf-token>" \
  -b "tayt_session=<session-token>; XSRF-TOKEN=<xsrf-token>" \
  -d '{}' \
  http://localhost:8080/api/v1/studioRequests/<request-uuidv7>:cancel

# Instance Admin Studio request moderation queue (list pending, approve, and reject)
curl -i -b "tayt_session=<session-token>" "http://localhost:8080/api/v1/studioRequests?state=PENDING&pageSize=20"

curl -i -X POST \
  -H "Content-Type: application/json" \
  -H "Origin: http://localhost:8080" \
  -H "X-XSRF-TOKEN: <xsrf-token>" \
  -b "tayt_session=<session-token>; XSRF-TOKEN=<xsrf-token>" \
  -d '{}' \
  http://localhost:8080/api/v1/studioRequests/<request-uuidv7>:approve

curl -i -X POST \
  -H "Content-Type: application/json" \
  -H "Origin: http://localhost:8080" \
  -H "X-XSRF-TOKEN: <xsrf-token>" \
  -b "tayt_session=<session-token>; XSRF-TOKEN=<xsrf-token>" \
  -d '{"sharedReason":"Please submit under your full troupe name","privateReason":"Follow-up check completed"}' \
  http://localhost:8080/api/v1/studioRequests/<request-uuidv7>:reject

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
- YAML-bootstrapped Instance Admins, four-mode Studio onboarding (`ADMIN_ONLY`, `INVITE_ONLY`, `ADMIN_APPROVAL`, and `SELF_SERVE`), single-use magic-link Studio invites (`<origin>/#invite=<token>`), and Studio approval request workflows (cross-table `PENDING` Alias reservation, requester cancellation, and Instance Admin approval or dual-reason rejection) through the Skein web App, `/api/v1/studios`, `/api/v1/studioInvites*`, and `/api/v1/studioRequests*`.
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

Instance Admin bootstrapping, Studio registration, and `tayt_admin` concurrency limits are configured through YAML (or relaxed-binding `TAYT_*` environment variables):

| Property | Default | Purpose |
| --- | --- | --- |
| `tayt.database.admin.max-pool-size` | `6` | Maximum connections in the `tayt_admin` HikariCP pool. Must remain strictly greater than `tayt.auth.admin.max-concurrency` (`5 < 6`). |
| `tayt.auth.admin.max-concurrency` | `5` | Maximum concurrent requests across the `tayt_admin` authentication and admin bulkhead (`< tayt.database.admin.max-pool-size`), failing closed with HTTP `503` on saturation. The combined sum of `tayt.studios.create.max-concurrency`, `tayt.studios.invites.max-concurrency`, `tayt.studios.invites.inspect.max-concurrency`, and `tayt.studios.requests.max-concurrency` (`create + invites + invites.inspect + requests`) must stay strictly below this limit (`1 + 1 + 1 + 1 = 4 < 5`) to reserve `tayt_admin` headroom for session lookups, logins, and logouts. |
| `tayt.admin.bootstrap-emails` | `[]` | Verified User email addresses granted Instance Admin privileges at startup and Google OIDC sign-in. |
| `tayt.studios.registration.mode` | `ADMIN_ONLY` | Studio creation policy: `ADMIN_ONLY` (Instance Admins only, plus valid invite redemptions), `INVITE_ONLY` (Instance Admins or onboarded Users redeeming a single-use invite), `ADMIN_APPROVAL` (Instance Admins and valid invite redemptions create Studios directly, while onboarded Users within request and ownership limits submit requests for Instance Admin review), or `SELF_SERVE` (onboarded Users within quota create Studios directly, plus valid invite redemptions). |
| `tayt.studios.registration.max-owned-studios-per-user` | `3` | Maximum Studios a non-Instance Admin User may own during uninvited `SELF_SERVE` creation or combined `ownedStudioCount + openRequestCount` `ADMIN_APPROVAL` request submission (bypassed when redeeming an invite or when an Instance Admin approves a pending request, though resulting Studios still count toward future uninvited limits). |
| `tayt.studios.registration.max-open-requests-per-user` | `1` | Maximum `PENDING` Studio requests a non-Instance Admin User may hold concurrently in `ADMIN_APPROVAL` mode (must be at least `1`, and `ownedStudioCount + openRequestCount` must stay below `tayt.studios.registration.max-owned-studios-per-user`). |
| `tayt.studios.registration.invite-ttl` | `7d` | Lifetime for newly minted Studio magic-link invites, bounded between `1m` and `90d`. |
| `tayt.studios.max-concurrency` | `3` | Maximum concurrent Studio and own-request read requests (`GET /api/v1/studios*` and `GET /api/v1/studioRequests?mine=true`), shared across the `tayt_user` pool. |
| `tayt.studios.create.max-concurrency` | `1` | Maximum concurrent Studio creation requests (`POST /api/v1/studios`), failing closed with HTTP `503` on saturation. Must be at least `1`, and counted toward `create + invites + invites.inspect + requests < tayt.auth.admin.max-concurrency` (`1 + 1 + 1 + 1 = 4 < 5`). |
| `tayt.studios.invites.max-concurrency` | `1` | Maximum concurrent Instance Admin Studio invite management requests (`POST /api/v1/studioInvites`, `GET /api/v1/studioInvites`, and `POST /api/v1/studioInvites/{studioInvite}:revoke`), failing closed with HTTP `503` on saturation. Must be at least `1`, and counted toward `create + invites + invites.inspect + requests < tayt.auth.admin.max-concurrency`. |
| `tayt.studios.invites.inspect.max-concurrency` | `1` | Maximum concurrent user-facing invite preflight requests (`POST /api/v1/studioInvites:inspect`), isolated from Instance Admin invite management and failing closed with HTTP `503` on saturation. Must be at least `1`, and counted toward `create + invites + invites.inspect + requests < tayt.auth.admin.max-concurrency`. |
| `tayt.studios.requests.max-concurrency` | `1` | Maximum concurrent `tayt_admin` Studio request operations (`POST /api/v1/studioRequests`, Instance Admin `GET /api/v1/studioRequests`, and `POST /api/v1/studioRequests/{studioRequest}:cancel`, `:approve`, and `:reject`), failing closed with HTTP `503` on saturation. Must be at least `1`, and counted toward `create + invites + invites.inspect + requests < tayt.auth.admin.max-concurrency`. |

`tayt.admin.bootstrap-emails` is additive-only (`ON CONFLICT DO NOTHING`), so removing an email from configuration does not revoke an existing grant. To revoke an Instance Admin grant, remove the address from configuration and delete the user's row from `tayt_admin.instance_admins`. Studio invite and Studio request audit rows reference Users and Studios with `ON DELETE RESTRICT`, preserving invite redemption, revocation, and moderation history rather than cascading deletes.

To enable live Google sign-in or customize instance settings in Docker Compose, create a local `tayt.yaml` file and secret files (written without trailing newlines for database passwords using `printf '%s' "$SECRET" > secrets/tayt.database.user.password`, and owned with restrictive `0400` permissions for the `server` image's pinned `10001:10001` non-root UID/GID) and mount them via a `compose.override.yaml`:

```yaml
# Example /etc/tayt/tayt.yaml
tayt:
  public-base-url: "http://localhost:8080"
  database:
    admin:
      max-pool-size: 6
  auth:
    google:
      client-id: "<your-google-client-id>"
      issuer-uri: "https://accounts.google.com"
    admin:
      max-concurrency: 5
  admin:
    bootstrap-emails:
      - "ops@example.org"
  studios:
    registration:
      mode: "ADMIN_ONLY" # or "INVITE_ONLY", "ADMIN_APPROVAL", or "SELF_SERVE"
      max-owned-studios-per-user: 3
      max-open-requests-per-user: 1
      invite-ttl: "7d"
    max-concurrency: 3
    create:
      max-concurrency: 1
    invites:
      max-concurrency: 1
      inspect:
        max-concurrency: 1
    requests:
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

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

# Optional. Leave unset to start with Google sign-in disabled:
# export TAYT_AUTH_GOOGLE_CLIENT_ID="<your-google-client-id>"
# export TAYT_AUTH_GOOGLE_CLIENT_SECRET="<your-google-client-secret>"
# export TAYT_PUBLIC_BASE_URL="http://localhost:8080"

docker compose up --build
```

When `server` starts, it runs database migrations from `:migration` first, clears the migration credentials from its environment, and then starts `:server`. Once the containers are healthy, open the Skein web App in a browser at the URL set in `TAYT_PUBLIC_BASE_URL` (default `http://localhost:8080`).

You will see the welcome view while signed out. When Google OIDC credentials are configured, signing in takes a new User through first-time onboarding (display name, pronouns, and optional background) and then opens the workspace where they can view and edit their Profile or sign out.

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

While the local stack is running, you can inspect health, authentication, and Profile endpoints through the Front Door Proxy. Mutating requests (`POST /api/auth/logout`, `PATCH /api/v1/users/{user}/profile`, and `POST /api/v1/users/{user}:completeOnboarding`) require the `XSRF-TOKEN` cookie from `GET /api/auth/session` echoed in the `X-XSRF-TOKEN` header alongside a same-origin `Origin` header.

```shell
# Public endpoints
curl -i http://localhost:8080/healthz
curl -i http://localhost:8080/api/auth/session

# Authenticated Profile and pronoun preset reads (requires a tayt_session cookie)
curl -i -b "tayt_session=<session-token>" http://localhost:8080/api/v1/users/me/profile
curl -i -b "tayt_session=<session-token>" http://localhost:8080/api/v1/pronounPresets

# Authenticated mutation with SPA CSRF and Origin headers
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
- Structured ECS JSON server logging paired with `X-Trace-Id` Correlation ID response headers.

Planned capabilities for 1.0 include public Event discovery, structured Intake Forms, Registration and waitlist management, volunteer Shift coordination, Packet delivery, and an offline-capable web App for Schedules and Venue maps. See [DESIGN.md](DESIGN.md) for the full vision and roadmap.

## Configuration

[compose.yaml](compose.yaml) and [server/src/main/resources/application.properties](server/src/main/resources/application.properties) read runtime settings from environment variables.

| Variable | Required | Default | Purpose |
| --- | --- | --- | --- |
| `TAYT_DATABASE_SUPERUSER_PASSWORD` | Yes (Compose) | None | PostgreSQL superuser password used only by `database`. |
| `TAYT_DATABASE_MIGRATION_PASSWORD` | Yes (Compose, `:migration`) | None | Password for the `tayt` role used by `:migration`. |
| `TAYT_DATABASE_ADMIN_PASSWORD` | Yes (Compose, `:server`) | None | Password for the `tayt_admin` role used by `:server`. |
| `TAYT_DATABASE_USER_PASSWORD` | Yes (Compose, `:server`) | None | Password for the `tayt_user` role used by `:server`. |
| `TAYT_HTTP_PORT` | No | `8080` | Host port mapped to the `haproxy` Front Door Proxy. |
| `TAYT_PUBLIC_BASE_URL` | No | `http://localhost:8080` | Public origin for OAuth redirects, secure cookies, and same-origin checks. |
| `TAYT_AUTH_GOOGLE_CLIENT_ID` | No | Empty | Google OAuth 2.0 client ID for sign-in. |
| `TAYT_AUTH_GOOGLE_CLIENT_SECRET` | No | Empty | Google OAuth 2.0 client secret for sign-in. |
| `TAYT_AUTH_GOOGLE_ISSUER_URI` | No | `https://accounts.google.com` | OIDC issuer override for `:server`. |
| `TAYT_DATABASE_NAME` | No | `tayt` | PostgreSQL database name in [compose.yaml](compose.yaml). |
| `TAYT_DATABASE_URL` | No | `jdbc:postgresql://localhost:5432/tayt` | JDBC connection URL for standalone `:migration` and `:server` runs. |

When `TAYT_AUTH_GOOGLE_CLIENT_ID` or `TAYT_AUTH_GOOGLE_CLIENT_SECRET` is empty, the stack still starts cleanly with Google sign-in disabled. To enable live Google sign-in, configure a Google Cloud OAuth 2.0 Web Application client with `<TAYT_PUBLIC_BASE_URL>/api/auth/callback/google` as an authorized redirect URI.

In-process OpenTelemetry tracing is enabled by default, while external OTLP exporters stay disabled so local runs produce no collector errors. See [server/src/main/resources/application.properties](server/src/main/resources/application.properties) for optional `TAYT_OTEL_*` and concurrency overrides.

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

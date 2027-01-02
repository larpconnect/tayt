# build-ci-and-docs Specification

## Purpose
Defines the GitHub Actions continuous integration pipeline and root developer build documentation that verify and explain how to build, test, format, and run the **Tayt** repository.

## Requirements

### Requirement: GitHub Actions continuous integration verification
The repository SHALL define `.github/workflows/ci.yml` to set up Java 25 and Gradle on a Docker-capable runner and execute `./gradlew check build`—including `:frontend` auto-provisioned Node 26 LTS checks and `:integration` ArchUnit, Docker Compose HTTP, and Testcontainers Chromium Cucumber scenarios—on pushes and pull requests.

#### Scenario: Pull request triggers CI verification
- **GIVEN** a pull request or push targets the default branch
- **WHEN** the `.github/workflows/ci.yml` workflow executes
- **THEN** it runs `./gradlew check build` using the repository Gradle wrapper on JDK 25 (with `:frontend` automatically provisioning its pinned Node 26 LTS toolchain) and reports success only when Java and frontend formatting, static analysis, OpenAPI contract checks, unit tests, coverage verification, `:integration` ArchUnit and Docker Compose + Chromium Cucumber suites, and bundle/distribution packaging all succeed

#### Scenario: CI surfaces failures on verification errors
- **GIVEN** a commit introduces a Java or `:frontend` formatting, static analysis, OpenAPI contract, unit test, coverage, ArchUnit, or Docker Compose / Chromium acceptance failure
- **WHEN** the `.github/workflows/ci.yml` workflow executes
- **THEN** the workflow fails and uploads verification report artifacts (including Gradle and `:frontend` reports) to assist diagnosis

### Requirement: Developer build instructions in README
The repository root SHALL provide `README.md` documenting Java 25 and Docker Compose prerequisites, the ten-module layout, Gradle and `docker compose` commands with fail-closed database **Ephemeral Credential** variables, layered YAML and `/run/secrets/tayt/` configuration (`tayt.admin.*` and `tayt.studios.*`), `/healthz`, `/api/auth/*`, `/api/v1/*` (**Studios**, invites, and approval requests), SPA CSRF headers, and ECS JSON `X-Trace-Id` **Correlation ID** usage.

#### Scenario: Developer builds and verifies the repository using README instructions
- **GIVEN** a developer reads `README.md` after cloning the repository
- **WHEN** they follow the documented commands for building, running `./gradlew check build` and `:frontend` verification/build tasks, packaging/running `:migration` and `:server`, exporting `TAYT_DATABASE_SUPERUSER_PASSWORD`, `TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, and `TAYT_DATABASE_USER_PASSWORD` for `docker compose up --build` (plus mounting `/etc/tayt/tayt.yaml` and `/run/secrets/tayt/` when enabling live Google sign-in, `tayt.admin.bootstrap-emails`, `tayt.studios.registration.*` across `ADMIN_ONLY`, `INVITE_ONLY`, `ADMIN_APPROVAL`, and `SELF_SERVE` including `max-open-requests-per-user` and `invite-ttl`, `tayt.studios.{create,invites,requests}.*`, and custom `tayt.public-base-url` settings), visiting `http://localhost:8080/` (or `http://localhost:8080/#invite=<token>`) in a browser to complete first-time onboarding, edit their **Profile**, mint/redeem **Studio** magic-link invites, submit/review **Studio** approval requests, and create or view **Studios**, querying `/healthz`, `/api/auth/session`, `/api/v1/studios*`, `/api/v1/studioInvites*`, and `/api/v1/studioRequests*` (sending `XSRF-TOKEN` + `X-XSRF-TOKEN` on mutating HTTP calls), and inspecting `X-Trace-Id` response headers against `docker compose logs server` ECS JSON output
- **THEN** every documented command and service/directory name matches the actual Gradle tasks, ten-module names, four-container Compose topology (`haproxy`, `frontend`, `server`, `database`), layered YAML and secret-tree configuration contract, public `/healthz`, `/api/auth/*`, and `/api/v1/*` endpoints, `/#invite=<token>` magic-link and `ADMIN_APPROVAL` request workflows, SPA CSRF mutation convention, and structured logging / **Correlation ID** behavior in the repository

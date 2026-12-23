# build-ci-and-docs Specification

## Purpose
Defines the GitHub Actions continuous integration pipeline and root developer build documentation that verify and explain how to build, test, format, and run the **Tayt** repository.

## Requirements

### Requirement: GitHub Actions continuous integration verification
The repository SHALL define a GitHub Actions workflow at `.github/workflows/ci.yml` that checks out the repository, sets up Java 25 and Gradle on a Docker-capable runner, and executes full verification and build tasks—including `:integration` ArchUnit checks and Testcontainers Docker Compose Cucumber acceptance scenarios—on pushes and pull requests.

#### Scenario: Pull request triggers CI verification
- **GIVEN** a pull request or push targets the default branch
- **WHEN** the `.github/workflows/ci.yml` workflow executes
- **THEN** it runs `./gradlew check build` using the repository Gradle wrapper on JDK 25 and reports success only when compilation, formatting, static analysis, unit tests, coverage verification, `:integration` ArchUnit and Docker Compose Cucumber suites, and packaging all succeed

#### Scenario: CI surfaces failures on verification errors
- **GIVEN** a commit introduces a formatting, static analysis, OpenAPI contract, unit test, coverage, ArchUnit, or Docker Compose acceptance failure
- **WHEN** the `.github/workflows/ci.yml` workflow executes
- **THEN** the workflow fails and uploads verification report artifacts to assist diagnosis

### Requirement: Developer build instructions in README
The repository root SHALL provide a `README.md` (aligned with `DESIGN.md`) documenting Java 25 and Docker Compose prerequisites, the nine-module layout (`:parent`, `:bom`, `:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:integration`), and copy-pasteable Gradle (`:migration` and `:server`) and `docker compose` commands—including the four role-scoped **Ephemeral Credential** password variables—to build, verify, run the stack, and query `GET /healthz`.

#### Scenario: Developer builds and verifies the repository using README instructions
- **GIVEN** a developer reads `README.md` after cloning the repository
- **WHEN** they follow the documented commands for building, running `./gradlew check build`, packaging/running `:migration` (`:migration:installDist`, `:migration:run`), exporting `TAYT_DATABASE_SUPERUSER_PASSWORD`, `TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, and `TAYT_DATABASE_USER_PASSWORD` for `docker compose up --build`, and querying `/healthz`
- **THEN** every documented command matches the actual Gradle tasks, nine-module names, fail-closed Compose credential configuration, and `/healthz` endpoint in the repository

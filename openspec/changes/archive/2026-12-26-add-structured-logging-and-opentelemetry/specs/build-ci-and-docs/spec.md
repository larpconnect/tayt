## MODIFIED Requirements

### Requirement: Developer build instructions in README
The repository root SHALL provide `README.md` (aligned with `DESIGN.md` and `glossary/technical.md`) documenting Java 25 and Docker Compose prerequisites, the ten-module layout, Gradle and `docker compose` commands with required database **Ephemeral Credential** variables and optional `TAYT_AUTH_GOOGLE_*` / `TAYT_PUBLIC_BASE_URL` settings, `/`, `/healthz`, `/api/auth/*`, and `:server` ECS JSON logging with `X-Trace-Id` **Correlation ID** usage.

#### Scenario: Developer builds and verifies the repository using README instructions
- **GIVEN** a developer reads `README.md` after cloning the repository
- **WHEN** they follow the documented commands for building, running `./gradlew check build` and `:frontend` verification/build tasks, packaging/running `:migration` and `:server`, exporting `TAYT_DATABASE_SUPERUSER_PASSWORD`, `TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, and `TAYT_DATABASE_USER_PASSWORD` (plus optional `TAYT_AUTH_GOOGLE_*` and `TAYT_PUBLIC_BASE_URL` variables when enabling live Google sign-in) for `docker compose up --build`, visiting `http://localhost:8080/` in a browser, querying `/healthz` and `/api/auth/session`, and inspecting `X-Trace-Id` response headers against `docker compose logs server` ECS JSON output
- **THEN** every documented command and service/directory name matches the actual Gradle tasks, ten-module names, four-container Compose topology (`haproxy`, `frontend`, `server`, `database`), database and optional Google OIDC credential configuration, public endpoints, and structured logging / **Correlation ID** behavior in the repository

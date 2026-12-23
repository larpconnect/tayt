## MODIFIED Requirements

### Requirement: Developer build instructions in README
The repository root SHALL provide a `README.md` (aligned with `DESIGN.md`) documenting Java 25 and Docker Compose prerequisites, the nine-module layout (`:parent`, `:bom`, `:test`, `:common`, `:api`, `:database`, `:migration`, `:server`, `:integration`), and copy-pasteable Gradle (`:migration` and `:server`) and `docker compose` commands—including the four role-scoped **Ephemeral Credential** password variables—to build, verify, run the stack, and query `GET /healthz`.

#### Scenario: Developer builds and verifies the repository using README instructions
- **GIVEN** a developer reads `README.md` after cloning the repository
- **WHEN** they follow the documented commands for building, running `./gradlew check build`, packaging/running `:migration` (`:migration:installDist`, `:migration:run`), exporting `TAYT_DATABASE_SUPERUSER_PASSWORD`, `TAYT_DATABASE_MIGRATION_PASSWORD`, `TAYT_DATABASE_ADMIN_PASSWORD`, and `TAYT_DATABASE_USER_PASSWORD` for `docker compose up --build`, and querying `/healthz`
- **THEN** every documented command matches the actual Gradle tasks, nine-module names, fail-closed Compose credential configuration, and `/healthz` endpoint in the repository

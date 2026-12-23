## MODIFIED Requirements

### Requirement: Developer build instructions in README
The repository root SHALL provide a `README.md` (aligned with `DESIGN.md` naming `:database`) documenting Java 25 and Docker Compose prerequisites, the eight-module structure (`:parent`, `:bom`, `:test`, `:common`, `:api`, `:database`, `:server`, `:integration`), and copy-pasteable Gradle and `docker compose` commands—including supplying a `TAYT_DATABASE_PASSWORD` **Ephemeral Credential**—to build, verify, run the stack, and query `GET /healthz`.

#### Scenario: Developer builds and verifies the repository using README instructions
- **GIVEN** a developer reads `README.md` after cloning the repository
- **WHEN** they follow the documented commands for building, running `./gradlew check build`, supplying `TAYT_DATABASE_PASSWORD` to `docker compose up --build`, and querying `/healthz`
- **THEN** every documented command matches the actual Gradle tasks, eight-module names, fail-closed Compose credential configuration, and `/healthz` endpoint in the repository

# build-ci-and-docs Specification

## Purpose
Defines the GitHub Actions continuous integration pipeline and root developer build documentation that verify and explain how to build, test, format, and run the **Tayt** repository.

## Requirements

### Requirement: GitHub Actions continuous integration verification
The repository SHALL define a GitHub Actions workflow at `.github/workflows/ci.yml` that checks out the repository, sets up Java 25 and Gradle, and executes full verification and build tasks on pushes and pull requests.

#### Scenario: Pull request triggers CI verification
- **GIVEN** a pull request or push targets the default branch
- **WHEN** the `.github/workflows/ci.yml` workflow executes
- **THEN** it runs `./gradlew check build` using the repository Gradle wrapper on JDK 25 and reports success only when compilation, formatting, static analysis, unit tests, coverage verification, and packaging all succeed

#### Scenario: CI surfaces failures on verification errors
- **GIVEN** a commit introduces a formatting, static analysis, test, or coverage failure
- **WHEN** the `.github/workflows/ci.yml` workflow executes
- **THEN** the workflow fails and uploads verification report artifacts to assist diagnosis

### Requirement: Developer build instructions in README
The repository root SHALL provide a `README.md` documenting prerequisites, the initial five-module structure, and copy-pasteable Gradle wrapper commands to build, verify, format, and run the project.

#### Scenario: Developer builds and verifies the repository using README instructions
- **GIVEN** a developer reads `README.md` after cloning the repository
- **WHEN** they follow the documented commands for building, verifying, formatting, and running `:server`
- **THEN** every documented command matches the actual Gradle wrapper tasks and module names in the repository

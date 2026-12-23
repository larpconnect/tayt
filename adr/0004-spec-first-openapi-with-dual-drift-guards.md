---
status: "accepted"
date: 2026-12-22
decision-makers: dclements
consulted: Repository design docs (DESIGN.md, AGENTS.md) and bootstrap-serving-infrastructure change
informed: All Tayt contributors and agents
---

# ADR-0004: Enforce Spec-First OpenAPI 3.1 JSON Contracts via Native Java 25 Records and Dual Automated Drift Guards

## Context and Problem Statement

**Tayt** mandates spec-first API development with JSON as the universal payload lingua franca while simultaneously enforcing strict compile-time and bytecode quality gates across all Java modules (`ADR-0001`: Spotless `google-java-format`, Checkstyle `maxWarnings = 0`, ErrorProne + NullAway in JSpecify **Null-Marked** mode, SpotBugs `Effort.MAX`, and JaCoCo `85%` line / `90%` branch thresholds). Build-time OpenAPI code generators typically emit mutable, nullable boilerplate requiring broad static-analysis and coverage exclusions, yet hand-written DTOs without automated contract enforcement inevitably drift from the OpenAPI specification.

How should **Tayt** author OpenAPI 3.1 contracts and prevent divergence between the specification, Java HTTP handlers, and reverse-proxy fallback responses?

## Decision Drivers

- Maintain the OpenAPI 3.1 JSON specification (`openapi.json`) as an authoritative, spec-first contract with closed payload schemas (`additionalProperties: false`).
- Keep 100% of Java DTOs and controllers native, immutable, JSpecify **Null-Marked** Java 25 `record` and `enum` types without carving generated-source exemptions into `tayt-common` quality gates.
- Detect drift in *both* directions: unimplemented OpenAPI routes, undocumented Spring MVC routes, status-code/media-type mismatches, payload schema violations, and reverse-proxy fallback JSON drift.

## Considered Options

- Canonical OpenAPI 3.1 JSON (`openapi.json`) + native `@NullMarked` Java 25 `record` DTOs + dual automated drift guards (Spring MVC route-parity verification and JSON Schema 2020-12 wire validation across slice and Cucumber tests).
- Build-time Java interface and model generation via `openapi-generator` with `build/generated` excluded from static analysis and JaCoCo gates.
- Build-time `openapi-generator` paired with runtime wire validation in Cucumber.
- Hand-written OpenAPI specification and Java DTOs without automated contract verification.

## Decision Outcome

Chosen option: "Canonical OpenAPI 3.1 JSON (`openapi.json`) + native `@NullMarked` Java 25 `record` DTOs + dual automated drift guards (Spring MVC route-parity verification and JSON Schema 2020-12 wire validation across slice and Cucumber tests)", because it preserves full static-analysis and null-safety rigor across all Java code while catching strictly broader contract drift (including undocumented Spring endpoints, status-specific schema mismatches, and HAProxy fallback payloads) than code generation alone.

- Canonical HTTP contracts are authored first in `api/src/main/resources/openapi/openapi.json` (OpenAPI `3.1.x`) using closed object schemas (`additionalProperties: false`).
- Request and response payloads in `:api` are implemented as native, immutable `@NullMarked` Java 25 `record` and `enum` types serialized via Jackson.
- **Guard 1 — Route-Parity Test (`:api`)**: Compares every `(path, HTTP method)` declared in `openapi.json` against Spring MVC's registered `RequestMappingHandlerMapping` routes so neither unimplemented spec operations nor undocumented Spring routes can pass `./gradlew check`.
- **Guard 2 — Wire-Level Schema Validator (`:api` and `:integration`)**: Validates actual HTTP exchanges `(method, path, status, contentType, body)` against `openapi.json` using JSON Schema Draft 2020-12 (`com.networknt:json-schema-validator`) in both `RestTestClient` slice tests and end-to-end Cucumber scenarios through the HAProxy **Front Door Proxy** (including HAProxy-originated error responses).

### Consequences

- Good, because every DTO and controller remains clean, idiomatic Java 25 verified by ErrorProne/NullAway, Checkstyle, SpotBugs, Spotless, and JaCoCo without generated-code exclusions.
- Good, because undocumented Spring endpoints, wrong HTTP status codes (`ResponseEntity<?>`), and reverse-proxy JSON error fallbacks are all validated against `openapi.json`.
- Good, because JaCoCo's `90%` branch threshold forces tests to exercise both success and error branches, ensuring every response branch passes through the wire validator.
- Bad, because DTO field drift is caught during `./gradlew test` / `./gradlew check` rather than during `compileJava`, and developers write small `record` declarations alongside `openapi.json`.

### Confirmation

- `api/src/main/resources/openapi/openapi.json` defines every public HTTP endpoint with closed JSON schemas.
- `./gradlew :api:test` runs the Spring route-parity test and wire-validated HTTP slice tests; `./gradlew :integration:check` runs wire-validated Cucumber scenarios through HAProxy.
- `build-logic` contains zero generated-code exclusions for OpenAPI sources.

## Pros and Cons of the Options

### Canonical `openapi.json` + native `@NullMarked` Java 25 `record`s + dual drift guards

Author `openapi.json` first, write concise Java `record` DTOs, and enforce route parity + JSON Schema 2020-12 wire validation in tests.

- Good, because it preserves zero-exception static analysis and JSpecify null safety across the entire codebase.
- Good, because it validates actual wire JSON, HTTP status codes, `Content-Type` headers, undocumented routes, and HAProxy responses.
- Bad, because `record` definitions mirror `openapi.json` schemas manually.

### Build-time `openapi-generator` with quality-gate exclusions

Generate Spring controller interfaces and DTO classes from `openapi.json` during Gradle builds and exclude `build/generated` from Spotless, Checkstyle, NullAway, SpotBugs, and JaCoCo.

- Good, because DTO property renames fail during `compileJava`.
- Bad, because generated classes use nullable/mutable patterns that weaken `@NullMarked` boundaries, require carving exclusions into `tayt-common` (triggering human-review governance), and still miss undocumented controllers, wrong `ResponseEntity` status codes, and HAProxy fallback drift.

### Hybrid `openapi-generator` + Cucumber wire validator

Combine generated Java interfaces/DTOs (with linter exclusions) and wire validation in `:integration`.

- Good, because it provides both compile-time interface checks and end-to-end wire checks.
- Bad, because it pays the full build-complexity and linter-exclusion cost of code generation while duplicating what route-parity + wire validation already catch cleanly.

### Unverified hand-written spec and DTOs

Maintain `openapi.json` as static documentation without automated route or wire validation.

- Good, because it requires no schema-validator test dependency.
- Bad, because silent contract drift is inevitable as endpoints evolve.

## More Information

- Related change: `openspec/changes/bootstrap-serving-infrastructure/design.md`
- Related spec: `openspec/changes/bootstrap-serving-infrastructure/specs/healthcheck-api/spec.md`
- Revisit trigger: If a lightweight generator emerges that produces idiomatic `@NullMarked` immutable Java 25 `record`s passing all `tayt-common` static analysis and JaCoCo branch gates without exclusions, or when external client SDK generation is introduced.

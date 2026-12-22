# ADR Review Manifest

- Status: completed
- Review date: 2026-12-21

## Review Summary

ADR review completed for `initialize-gradle-build-foundation`. Both qualifying repository-level architectural decisions were revised where requested (`tayt-common` shared base plugin in `ADR-0001`), approved by `dclements`, and marked `accepted`.

## In-Force ADRs Reviewed

- None - `adr/` had no prior in-force ADRs.

## New Durable ADRs Created

- `adr/0001-centralize-build-and-quality-gates-in-convention-plugins.md` (`accepted`) - Centralize shared build and quality gates in `build-logic` via `tayt-common` shared across `tayt-library`, `tayt-application`, and `tayt-platform`.
- `adr/0002-centralize-versions-in-catalog-and-platforms.md` (`accepted`) - Centralize versions in `gradle/libs.versions.toml` and govern external vs. internal constraints through the `:parent` and `:bom` **Java Platforms**.

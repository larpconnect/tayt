# Glossary Reference

| Term | Source Glossary | Context |
| --- | --- | --- |
| Tayt | `glossary/business.md` | Internal project name of the repository gaining the `:frontend` module, Caddy container, and browser acceptance suite. |
| Skein | `glossary/business.md` | Public product identity presented in the web shell header and Progressive Web App manifest metadata. |
| App | `glossary/business.md` | User-facing web application shell rendered by SolidJS and delivered through the Front Door Proxy. |
| Studio | `glossary/business.md` | Organization tenant tier whose upcoming end-to-end features will build atop this frontend foundation. |
| Individual | `glossary/business.md` | Person-level participant tier whose upcoming end-to-end workflows will build atop this frontend foundation. |
| Walking Skeleton | `glossary/technical.md` | Minimal runnable end-to-end platform baseline completed by adding the containerized web frontend and browser E2E verification. |
| Steel Wire | `glossary/technical.md` | End-to-end vertical feature delivery discipline enabled once frontend, proxy, API, migration, and database tiers are all wired together. |
| Static Web Tier | `glossary/technical.md` | Read-only, unprivileged Caddy container (`frontend`) serving compiled static assets, `manifest.webmanifest`, `/.well-known/security.txt`, and an internal health probe outside the JVM. |
| Front Door Proxy | `glossary/technical.md` | HAProxy ingress container (`haproxy`) splitting routes between `:server` (`/healthz`, `/api/*`) and the Caddy Static Web Tier while denying `/actuator/*`. |
| Convention Plugin | `glossary/technical.md` | New `tayt-frontend` plugin in `build-logic` (composing `tayt-common`) enforcing Node provisioning, Spotless Biome formatting, static checks, and Vitest coverage gates. |
| Version Catalog | `glossary/technical.md` | Centralized `gradle/libs.versions.toml` manifest governing `gradle-node-plugin`, Biome, and Testcontainers Selenium coordinates. |
| Java Platform | `glossary/technical.md` | The `:parent` and `:bom` Gradle platform modules kept scoped strictly to JVM dependencies while `:frontend` manages npm dependencies via `package-lock.json`. |
| Package-to-Module Parity | `glossary/technical.md` | Java namespace invariant (`org.larpconnect.tayt.<module>`) preserved across the seven compiled Java modules without forcing artificial Java sources into `:frontend`. |
| Module Composition Root | `glossary/technical.md` | The `:server` Spring Boot entry-point module whose health status is queried and displayed by the frontend shell, including when `:server` is degraded or stopped. |
| Internal Management Port | `glossary/technical.md` | Isolated port `8081` on `:server` probed by HAProxy and kept unreachable from external browser traffic. |
| Liveness Probe | `glossary/technical.md` | `/actuator/health/liveness` endpoint on `:8081` used by HAProxy to track `server` availability for backend-scoped JSON `500` fallback. |
| Readiness Probe | `glossary/technical.md` | `/actuator/health/readiness` endpoint on `:8081` kept isolated on `:server`'s management port alongside public `/healthz`. |
| Ephemeral Credential | `glossary/technical.md` | Per-run `SecureRandom` database role passwords provisioned by `:integration` when booting the four-service Compose stack for Cucumber HTTP and Chromium tests. |

# Tayt 1.0 — System Design

## Product Vision & Scope Boundaries

Tayt is a multi-tenant community platform for live-action role-playing (larp) studios and adjacent participatory arts groups—including murder mystery hosts, improv troupes, and interactive theatre studios. It unifies public event discovery, structured participant intake, day-of live operations, and privacy-first safety governance into a single coherent platform built around community stewardship rather than extractive monetization.

### Included in 1.0 / MVP

* **Dual-Plane Tenancy:** Global participant accounts paired with strict studio-isolated data enforced at the database layer via PostgreSQL Row-Level Security (RLS).
* **End-to-End Event Spine:** Studio administration, configurable domain terminology (e.g., *Game / Show*, *Player / Cast*, *GM / Stage Manager*; this should also make _localization_ easy), public event pages, reusable structured intake forms, roster and waitlist management, volunteer/NPC shift coordination, live schedule updates, and document/packet delivery.
* **Privacy & Safety Governance:** Role separation between door/logistics volunteers and safety/sanctuary officers, event-scoped consent snapshots with automatic retention expiration, and immutable read audit logs for sensitive participant disclosures.
* **Retreat-Grade Offline PWA:** Installable mobile-first Progressive Web App that caches active event schedules, venue maps, safety contacts, and assigned packets locally for low-signal or dead-zone venues, plus queued offline door check-in.
* **Outbound-Only Interoperability:** Server-rendered public event pages with Open Graph (`og:*`) and JSON oEmbed link previews, iCalendar (`.ics`) feeds, Atom / JSON Feed 1.1 syndication, versioned OpenAPI JSON representations, and configurable Discord announcement webhooks. All interoperability flows outbound through unified output formats to external ecosystems (calendars, chat platforms, and search engines).
* **Community-Retention Monetization:** Pass-through ticketing via Stripe Connect Direct Charges, manual/external payment tracking, sliding-scale and scholarship ticket pools, one-click full studio exports, and hosted server studio subscription tiers. We do this in an open source platform to encourage community participation.

### Deferred Features and Target Versions

* **Automated Constraint-Casting Workbench (1.1):** Human-in-the-loop constraint-casting solver and role-assignment workflows built on top of the 1.0 Structured Intake Form tables.
* **Community Commons & Chronological Spaces (1.2):** Regional prop, costume, and venue lending boards alongside chronological, non-algorithmic studio discussion spaces.
* **Native iOS and Android Store Apps (2.0):** Native mobile store binaries.
* **Optional Federation Extension (2.x–3.x) & Extended Outbound Projections (2.x):** Federated protocol adapter subscribing to the transactional outbox and AsyncAPI event stream, plus additional unified outbound projections (such as JSCalendar or search markup).

---

## Technical Architecture

```mermaid
flowchart TB
    Browser["Web & Mobile Browsers<br/>(Installable Offline PWA)"]
    External["Calendars (.ics) · Feeds<br/>Discord · Link Unfurlers"]

    HAProxy["HAProxy Edge<br/>TLS · HTTP/2 · Rate Limiting · Routing"]
    Caddy["Caddy Static Server<br/>Compiled SolidJS PWA Bundle"]

    subgraph App["Tayt Modular Monolith — Java 25+ / Spring Boot (Virtual Threads)"]
        direction TB
        Modules["Domain Modules: Discovery · Event Ops · Payments<br/>SSR Public Pages (JTE) · OpenAPI 3.1 REST · AsyncAPI 3.0 WS"]
        Kernel["Platform Kernel<br/>Global Identity · Studio RLS · RBAC · Caffeine L1 · Outbox"]
    end

    PG[("PostgreSQL 18+<br/>PostGIS · RLS")]
    MC[("Memcached<br/>Optional Shared L2")]
    RMQ[("RabbitMQ<br/>Async Jobs & Events")]
    S3[("SeaweedFS / S3<br/>Presigned Media")]

    Browser --> HAProxy
    External --> HAProxy
    HAProxy -->|Static PWA Assets| Caddy
    HAProxy -->|API · WS · SSR Pages| App
    App --> PG
    App --> MC
    App --> RMQ
    App --> S3
    Browser -.->|Direct Upload / Download| S3
```

## Architecture

### Build

Java modules are typically of the form: `org.larpconnect.<module-name>[.<subpackages>]*`. THey only have one top level package per `module`. 

- **Build System**: Gradle (9.9+)
- **Build Utilities and Convention Plugins**: `:build-logic`
- **Linting and Code Quality**:
  - ErrorProne
  - Spotless: Google Java Format
  - Checkstyle
  - JaCoCo
  - SpotBugs
- **Integration Tests**: `:integration`, written in `cucumber` and using `testcontainers`
  - `testcontainers` should not be used outside of `:integration`
- **Structure Conformance: `:integration`, written in `archunit`
- **Module Layout**:
  - `parent` — A java platform that sets version constraints and installs BOMs for the rest of the system. 
  - `bom` — A java platform that contains references to all of the **internal** dependencies (e.g., `common`, `server`, etc)
  - `migration` — A java application for conducting one-time migrations.
  - `build-logic` — The core build logic, convention plugins, etc for the system.
  - `common` — Common utilities.
  - `test` – Common utilities, conventions, and dependencies for test ecosystems to import. 
  - `api` — Defines the **contract** to the outside world and keeps it in sync, along with the parts of the system dedicated to processing API requests.
  - `db` — Database interaction layer. Wraps most of the database code.
  - `messaging` — Queue interction layer. Wraps the actual interactions with RabbitMQ.
  - `media` — S3 interaction layer. 
  - `cache` — Caching layer and utilities. 
  - `server` — Application. Runs the actual core logic of the server. 
- **Additional Directories**:
  - `web` — The web frontend of the application lives here. 
  - `openspec` — OpenSpec designs
  - `adr` — Architectural Decision Records. 
  - `glossary` — Common _system_ terms for things. Some parts of this language can be overriden for individual studios / individuals, but this defines the language that we use _within_ the application.
  - `docker` — Docker files
  - `.agents` — Agent configuration

### Backend Stack 
- **API**:
  - OpenAPI
  - AsyncAPI
  - Spring Web
- **Core Runtime**: Java 25 LTS (w/ Virtual Threads)
  - Core Libraries, in order 
    - Spring Ecosystem (Boot / Framework)
    - Mug
    - Caffeine
    - Guava
    - SLF4J
    - Resilience4j
    - Jackson
    - Hibernate ORM
    - Apache Commons
    - Logback (in application and testing)
  - Testing Libraries and Tools:
    - JUnit 6+
    - Mockito
    - AssertJ
    - testcontainers (in `:integration`)
    - Cucumber (in `:integration`)
    - ArchUnit (in `:integration`)
  - Frontend:
    - TypeScript
    - SolidJS
    - Vite
    - TailwindCSS
    - JTE
    - OpenGraph
    - Caddy
- **Database**: PSQL 18+
- **Message Queue**: RabbitMQ 4.4+
- **Default S3 Setup**: 1.3+
- **Reverse Proxy**: HAProxy
- **Deployment**: Docker Compose
- **Caching**: Caffeine, Memecached

### Deployment

While `compose` is used for testing and even production deployments, the following should not be deployed via `compose` in production environments:

- HAProxy
- PostgreSQL
- RabbitMQ

For HA deployments recommendations will be a little different and will be defined later. 

### Scale Considerations

To 1.0 we're largely looking at supporting up to 100 studios with up to 10k total participants, but intend to grow that over time to be able to support:

- 10k studios
- 50k+ monthly active users

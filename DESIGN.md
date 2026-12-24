# Tayt (Skein) 1.0 — System Design

## Product Vision & Scope Boundaries

Tayt is a multi-tenant community platform for live-action role-playing (larp) studios and adjacent participatory arts groups—including murder mystery hosts, improv troupes, and interactive theatre studios. It unifies public event discovery, structured participant intake, day-of live operations, and privacy-first safety governance into a single coherent platform built around community stewardship rather than extractive monetization.

The goal is to **facilitate organizers in creating spaces and running events**. It features:

- An **offline application** that syncs when it comes back into the range of wifi (or cell service). This can contain things like event schedules, venue maps, and tools to make check-in a breeze.
- Tools to preserve Discord for chat while treating Tayt as the **system of record** for organizer communications. Preserving and indexing those communications to make them less ephemeral.
- **Channeled communication** at and around events.
- **Rapid onboarding**, designed to be done at events: just take a picture of a QR code or insert a password and you have your character, schedule, and communication channels for the game at your fingertips.
- **Configurable terminology** for either localization purposes or to allow individual groups—such as interactive theatre groups—to define their own terms or use custom out-of-the-box templates.
- **Event management features** such as:
  - Structured casting forms
  - Roster and waitlist management
  - Volunteer shift coordination
  - Live schedule updates
  - Document preservation and delivery
- **Event discovery**, making it easy to find—or be alerted to—new events.
- **Designated safety officers** and facilitation tools.
- Clean **interoperability** with other systems through tools such as Open Graph, oembed headers, Calendar feeds, Atom / JSON Feed syndication, and connections to discord webhooks.
- An **API Contract** for building integrations into the system.
- **Facilitation without capture** of monetization tools. We will help connect to external payment platforms without requiring that we be that payment processor or that it sells through our store.
- **Easy export** of your own data for both migration and compliance reasons. 



### Deferred Features and Target Versions

* **Automated Constraint-Casting Workbench (1.1):** Human-in-the-loop constraint-casting solver and role-assignment workflows built on top of the 1.0 Structured Intake Form tables.
* **Community Commons & Chronological Spaces (1.2):** Regional prop, costume, and venue lending boards alongside chronological, non-algorithmic studio discussion spaces.
* **Native iOS and Android Store Apps (2.x):** Native mobile store binaries.
* **Optional Federation Extension (2.x–3.x) & Extended Outbound Projections (2.x):** Federated protocol adapter subscribing to the transactional outbox and AsyncAPI event stream, plus additional unified outbound projections (such as JSCalendar or search markup).
* **Other Interoperability Features**: Social media connectors, inbound connectors, etc.



## Technical Architecture

Note this represents a "final form" architecture, most of the features requiring, e.g., AMQP are not slated until 2.x.

```mermaid
flowchart TB
    Browser["Web & Mobile Browsers<br/>(Installable Offline PWA)"]
    External["Calendars (.ics) · Feeds<br/>Discord · Link Unfurlers"]

    HAProxy["HAProxy Edge<br/>TLS · HTTP/2 · Rate Limiting · Routing"]
    Caddy["Caddy Static Server<br/>Compiled SolidJS PWA Bundle"]

    subgraph App["Tayt Server Application — Java 25+ / Spring Boot"]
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

### Technical Features

- Easy integration with external OAuth Providers
- Magic links and other easy, passwordless sign-up and sign-in procedures
- Multitenanting with database boundaries enforced through PostgreSQL's RLS
- Scales both up and down: you can run a small instance without much difficulty, or you can go the extra mile and run  large-scale installation without making major changes in how the system runs.
- A Progressive Web App (PWA) for offline use, with a goal to have native apps in the future.
- Built in survey technology
- Event channels and coordination
- Individualized scheduling
- Data export, wipeout, auditing, and other governance tools
- Facilitation of safety and reporting before, during, and after events.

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
- **Structure Conformance**: `:integration`, written in `archunit`
- **Module Layout**:
  - `parent` — A java platform that sets version constraints and installs BOMs for the rest of the system. 
  - `bom` — A java platform that contains references to all of the **internal** dependencies (e.g., `common`, `server`, etc)
  - `migration` — A standalone, Spring-free Java CLI application for running Flyway schema migrations before `:server` launches.
  - `build-logic` — The core build logic, convention plugins, etc for the system.
  - `common` — Common utilities.
  - `test` – Common utilities, conventions, and dependencies for test ecosystems to import. 
  - `api` — Defines the **contract** to the outside world and keeps it in sync, along with the parts of the system dedicated to processing API requests.
  - `database` — Database interaction layer. Wraps most of the database code.
  - `messaging` — Queue interction layer. Wraps the actual interactions with RabbitMQ.
  - `media` — S3 interaction layer. 
  - `cache` — Caching layer and utilities. 
  - `server` — Application. Runs the actual core logic of the server. 
- **Additional Directories**:
  - `frontend` — The web frontend of the application lives here. 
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
- **Database**: PSQL 18+, Flyway (schema migrations)
- **Message Queue**: RabbitMQ 4.4+, AMQP 1.0
- **Reverse Proxy**: HAProxy (others may be used)
- **Deployment**: Docker Compose
- **Caching**: Caffeine, Memecached

### Deployment

While `compose` is used for testing and even simple production deployments, the following should not be deployed via `compose` in production environments:

- HAProxy
- PostgreSQL
- RabbitMQ

For HA deployments recommendations will be a little different and will be defined later. 

### Scale Considerations

To 1.0 we're largely looking at supporting up to 100 studios with up to 10k total participants, but intend to grow that over time to be able to support:

- 10k studios
- 50k+ monthly active users

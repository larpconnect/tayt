Feature: Policy-governed Studio onboarding, Instance Admin bootstrap, and AIP /api/v1/studios contracts
  Studio creation is governed by layered YAML configuration mounted at /etc/tayt/tayt.yaml.
  In ADMIN_ONLY mode regular users are blocked while YAML-bootstrapped Instance Admins create
  and delegate Studios with live non-UUID alias derivation. In SELF_SERVE mode onboarded users
  create Studios up to max-owned-studios-per-user with CSRF protection, alias validation,
  cursor pagination, dual UUIDv4 public id or alias lookup, and workspace quota feedback.

  Rule: ADMIN_ONLY mode restricts self-serve Studio creation while YAML-bootstrapped Instance Admins create and delegate Studios

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Regular user is blocked from creating studios in ADMIN_ONLY mode while bootstrapped Instance Admin delegates ownership via Chromium UI
      Given authentication state is clean and server studio configuration is in ADMIN_ONLY mode with bootstrap admin "ops@example.org"
      And regular user "Alice Vane" with email "alice.vane@example.org" and subject "google-sub-alice-studio-admin-only" has completed onboarding
      When the regular user views the workspace in headless Chromium and attempts to create a studio via API
      Then headless Chromium displays the ADMIN_ONLY studio restriction without a create button and POST /api/v1/studios fails with OpenAPI-valid 403
      When bootstrapped Instance Admin "Ops Director" with email "ops@example.org" and subject "google-sub-ops-admin-001" signs in via Chromium and creates studio "Raven Collective" delegating ownership to "alice.vane@example.org"
      Then headless Chromium shows the Instance Admin badge, auto-derives alias "raven-collective", and confirms delegated studio creation
      And GET /api/v1/studios by UUIDv4 public id and by alias "raven-collective" return identical OpenAPI-valid payloads with canonical resource names
      And the delegated regular user sees "Raven Collective" in GET /api/v1/studios with mine=true and in the headless Chromium workspace

    @tier2
    Scenario: Existing verified user matching bootstrap-emails receives Instance Admin privilege on startup reconciliation and unknown ownerEmail fails closed
      Given authentication state is clean and server studio configuration is in ADMIN_ONLY mode with bootstrap admin "ops@example.org"
      And verified user "Ops Director" with email "ops@example.org" and subject "google-sub-ops-startup-001" exists without an instance_admins row
      When the server restarts to run Instance Admin startup reconciliation
      Then GET /api/auth/session reports OpenAPI-valid instanceAdmin true and canCreateStudio true for "ops@example.org"
      And POST /api/v1/studios by "ops@example.org" with unknown ownerEmail "missing@example.org" returns OpenAPI-valid 404 problem details

    @tier2
    Scenario: Returning OIDC subject presenting an unverified bootstrap email claim is not elevated to Instance Admin
      Given authentication state is clean and server studio configuration is in ADMIN_ONLY mode with bootstrap admin "ops@example.org"
      And regular user "Carol Mercer" with email "carol.mercer@example.org" and subject "google-sub-carol-spoof-001" has completed onboarding
      When returning OIDC subject "google-sub-carol-spoof-001" re-authenticates presenting transient bootstrap email claim "ops@example.org"
      Then GET /api/auth/session reports OpenAPI-valid instanceAdmin false and canCreateStudio false for the returning user and instance_admins remains empty

  Rule: SELF_SERVE mode enforces onboarding, CSRF, non-UUID alias validation, pagination, dual lookup, and per-user ownership quotas

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Onboarded user creates studios in SELF_SERVE mode, validates alias and CSRF rules, paginates directory studios, and hits ownership quota
      Given authentication state is clean and server studio configuration is in SELF_SERVE mode with max 2 owned studios per user
      And un-onboarded studio user "Alice Vane" with email "alice.vane@example.org" and subject "google-sub-alice-self-serve" is authenticated via HTTP OIDC
      When the un-onboarded studio user attempts to create a studio via API
      Then the rejected studio creation fails closed with OpenAPI-valid status 403 problem details
      When "Alice Vane" completes onboarding and creates studio "42 Emerald Troupe!" via headless Chromium
      Then headless Chromium auto-derives alias "emerald-troupe", lists the new studio, and updates quota status to 1 of 2 studios used
      When clients probe missing CSRF, invalid non-UUID aliases, empty ownerEmail and C1/bidi control characters, duplicate alias, ownerEmail escalation, second studio creation, directory pagination, dual lookup, and quota exhaustion
      Then unauthenticated, missing-CSRF, ownerEmail-escalation, invalid-alias, empty-ownerEmail, control-character, duplicate-alias, and quota-exceeded studio requests return OpenAPI-valid ProblemDetail responses
      And paginated GET /api/v1/studios, mine=true filtering, dual UUIDv4 public id or alias lookups, and concurrent quota enforcement conform to OpenAPI 3.1
      And reloading the workspace in headless Chromium displays the 2 of 2 studio quota reached notice without a create button

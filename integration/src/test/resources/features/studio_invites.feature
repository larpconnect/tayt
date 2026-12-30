Feature: Studio magic-link invites, INVITE_ONLY mode, non-PII preflight inspection, and atomic redemption
  Instance Admins mint single-use 256-bit Studio magic-link invites stored only as 32-byte
  SHA-256 digests under tayt_admin.studio_invites, delivered out-of-band as <origin>/#invite=<token>
  fragments. Recipients see immediate URL fragment scrubbing into sessionStorage, non-PII preflight
  inspection across all six statuses, cross-mode quota-exempt atomic Studio creation with
  single-use concurrency locking and duplicate-alias rollback, and zero raw-token leakage in logs.

  Rule: INVITE_ONLY mode governs Studio creation and Instance Admin invite lifecycle endpoints conform to OpenAPI 3.1

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: INVITE_ONLY blocks uninvited regular users, permits Instance Admins, and binds invite-ttl from YAML
      Given studio invite API state is clean in INVITE_ONLY mode with bootstrap admin "ops@example.org" and invite TTL "PT2M"
      And invite API admin "Ops Director" with email "ops@example.org" and subject "google-sub-invite-ops-01" and regular user "Alice Vane" with email "alice.vane@example.org" and subject "google-sub-invite-alice-01" are onboarded
      When INVITE_ONLY session policy, uninvited creation, admin studio creation, and TTL invite minting are exercised
      Then GET /api/auth/session reports OpenAPI-valid INVITE_ONLY policy denying the regular user and permitting the Instance Admin
      And uninvited POST /api/v1/studios fails with OpenAPI-valid 403 for the regular user while the Instance Admin succeeds with 201
      And the minted invite honors the 2-minute invite-ttl and persists only its SHA-256 digest in PostgreSQL

    @tier1
    Scenario: Instance Admin mints, paginates newest-first without token exposure, revokes idempotently, and enforces API guards
      Given studio invite API state is clean in INVITE_ONLY mode with bootstrap admin "ops@example.org"
      And invite API admin "Ops Director" with email "ops@example.org" and subject "google-sub-invite-ops-02" and regular user "Bob Thorne" with email "bob.thorne@example.org" and subject "google-sub-invite-bob-02" are onboarded
      When the Instance Admin exercises invite minting, pagination, revocation, and negative auth, CSRF, media-type, and validation guards
      Then minted invites return OpenAPI-valid 201 responses with Location headers, 43-char tokens, normalized optional fields, and hashed database rows
      And paginated GET /api/v1/studioInvites returns newest-first computed states without exposing raw tokens or digests
      And revoking active and expired unredeemed invites returns idempotent 200 while revoking a redeemed invite returns 409
      And admin invite endpoints reject unauthenticated 401, missing-CSRF 403, non-admin 403, non-JSON 415, invalid payload or non-UUIDv7 400, and unknown UUIDv7 404 requests
      And server ECS logs, server stderr, and HAProxy logs contain zero raw invite tokens

  Rule: Authenticated POST /api/v1/studioInvites:inspect returns non-PII statuses across all six states with strict precedence

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier2
    Scenario: Preflight invite inspection enforces exact six-state precedence and strict zero-PII allowlist
      Given studio invite API state is clean in INVITE_ONLY mode with bootstrap admin "ops@example.org"
      And invite API admin "Ops Director" with email "ops@example.org" and subject "google-sub-invite-ops-03" and regular users "Alice Vane" ("alice.vane@example.org", "google-sub-invite-alice-03") and "Bob Thorne" ("bob.thorne@example.org", "google-sub-invite-bob-03") are onboarded
      When authenticated users inspect usable, email-mismatched, expired, redeemed, expired-redeemed, revoked, expired-revoked, unknown, and invalid studio invite requests
      Then all six studio invite inspect statuses conform to OpenAPI 3.1 with strict status and expireTime keys and zero PII leakage
      And studio invite inspect preserves ALREADY_REDEEMED and REVOKED precedence over EXPIRED and rejects 401, 403, and 400 error probes

  Rule: Atomic Studio redemption enforces onboarding, mutual exclusion, concurrency, rollback, and cross-mode quota exemption

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier2
    Scenario: Invite redemption enforces pre-onboarding, mutual exclusion, email and state guards, duplicate-alias rollback, and concurrent single-use locking
      Given studio invite API state is clean in INVITE_ONLY mode with bootstrap admin "ops@example.org"
      And invite API admin "Ops Director" with email "ops@example.org" and subject "google-sub-invite-ops-04" is onboarded with un-onboarded invitee "Cara Lin" ("cara.lin@example.org", "google-sub-invite-cara-04")
      When invite redemption probes exercise pre-onboarding, ownerEmail mutual exclusion, mismatch and terminal states, duplicate-alias rollback, replay, and barrier-synchronized concurrency
      Then pre-onboarding 403 and duplicate-alias 409 leave the invite unredeemed until a clean retry succeeds with 201
      And combined inviteToken with ownerEmail returns 400, email mismatch returns 403, unknown token returns 404, and expired, revoked, and replay redemptions return 409
      And barrier-synchronized concurrent invite redemption returns exactly one 201 and remaining 409 responses
      And server ECS logs, server stderr, and HAProxy logs contain zero raw invite tokens

    @tier3
    Scenario: Invite redemption succeeds quota-exempt across ADMIN_ONLY and SELF_SERVE modes and counts toward subsequent ownedStudioCount
      Given studio invite API state is clean for cross-mode redemption with bootstrap admin "ops@example.org" and regular user "Dana Reed" ("dana.reed@example.org", "google-sub-invite-dana-05")
      When invites are redeemed in ADMIN_ONLY mode and in SELF_SERVE mode at max 1 owned studio per user
      Then invite redemption succeeds with 201 in ADMIN_ONLY and while at SELF_SERVE quota and increments ownedStudioCount so subsequent uninvited SELF_SERVE creation returns 409

  Rule: Headless Chromium magic-link journeys scrub URL fragments, support Admin invite management, EMAIL_MISMATCH switching, and UI recovery

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier4
    Scenario: Instance Admin mints in Chromium UI, signed-out visitor redeems via scrubbed fragment link through OIDC and onboarding, and Admin verifies REDEEMED badge
      Given studio invite browser state is clean in INVITE_ONLY mode with bootstrap admin "ops@example.org"
      When Instance Admin "Ops Director" ("ops@example.org", "google-sub-browser-ops-01") mints an invite in the Chromium Studio invites panel and clicks copy
      And a signed-out visitor opens the minted magic link in headless Chromium, signs in as "Elena Moss" ("elena.moss@example.org", "google-sub-browser-elena-01"), completes onboarding, and creates studio "Starlight Guild"
      Then headless Chromium scrubbed the fragment immediately, carried the pending invite across OIDC and onboarding, hid ownerEmail during creation, and cleared sessionStorage on 201
      And the Instance Admin Chromium Studio invites panel displays REDEEMED with alias "starlight-guild" and revokes a second active invite
      And replaying the redeemed browser invite returns 409 and server ECS logs, server stderr, and HAProxy logs contain zero raw invite tokens

    @tier3
    Scenario: Chromium handles INVITE_ONLY guidance, malformed fragment scrubbing, EMAIL_MISMATCH switch-account versus ordinary sign-out, dismiss, and duplicate-alias UI recovery
      Given studio invite browser state is clean in INVITE_ONLY mode with bootstrap admin "ops@example.org"
      When Chromium exercises INVITE_ONLY regular-user view, malformed fragment scrubbing, dismiss and ordinary sign-out clearing, EMAIL_MISMATCH account switching, and duplicate-alias UI recovery
      Then regular users in INVITE_ONLY see invitation guidance without the admin invite panel and malformed fragments scrub to INVALID_TOKEN without storing a token
      And EMAIL_MISMATCH shows a zero-PII banner where switching accounts preserves sessionStorage while ordinary sign-out and dismiss clear it
      And the matching restricted-email user recovers from a duplicate-alias 409 error in Chromium without losing the pending invite token, redeems cleanly, and leaves zero raw invite tokens in server or proxy logs

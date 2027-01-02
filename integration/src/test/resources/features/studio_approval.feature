Feature: ADMIN_APPROVAL Studio request submission, cross-table Alias reservation, and dual-reason Instance Admin moderation
  In ADMIN_APPROVAL mode, onboarded non-Instance Admin users cannot create uninvited Studios
  directly and instead submit Studio approval requests that immediately reserve their preferred
  [a-z] non-UUID Alias across both active Studios and pending requests while enforcing per-user
  open-request and combined ownership caps. Requesters can cancel pending requests to release the
  Alias and slot, while Instance Admins moderate requests with unconditional approval or dual-reason
  rejection (requester-visible sharedReason and admin-only privateReason).

  Rule: ADMIN_APPROVAL governs session capabilities, cross-table Alias reservation, open-request and combined ownership caps, and requester cancellation

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: ADMIN_APPROVAL blocks uninvited direct Studio creation, reserves pending Aliases cross-table without burning invites, enforces caps, and releases Aliases on cancellation
      Given studio approval state is clean in ADMIN_APPROVAL mode with bootstrap admin "ops@example.org", max 2 owned studios, and max 1 open request per user
      And studio approval personas are authenticated with onboarded admin "ops@example.org" and regular users "alice.vane@example.org" and "bob.thorne@example.org" plus un-onboarded user "cara.lin@example.org"
      When ADMIN_APPROVAL session policy, direct-create denial, negative guards, concurrent open-request cap, cross-table pending alias reservation, cancellation, and combined ownership caps are exercised
      Then GET /api/auth/session reports ADMIN_APPROVAL capabilities and uninvited POST /api/v1/studios plus negative /api/v1/studioRequests guards fail closed with OpenAPI-valid ProblemDetail responses
      And pending studio requests reserve aliases across POST /api/v1/studioRequests and POST /api/v1/studios without burning invites, cancellation releases the alias and open slot, and combined owned-plus-open caps enforce 409

  Rule: Instance Admin dual-reason rejection isolates private notes and moderator attribution across HTTP, Chromium DOM, and logs while unconditional approval materializes live Studios

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Headless Chromium and HTTP verify dual-reason rejection privacy, freed Alias reuse, concurrent magic-link invite redemption, and unconditional Studio approval
      Given studio approval state is clean in ADMIN_APPROVAL mode with bootstrap admin "ops@example.org", max 1 owned studios, and max 1 open request per user
      When a regular user submits a studio request in headless Chromium, the Instance Admin rejects it with shared and private reasons, the user reuses the freed alias alongside a magic link invite redemption, and the Instance Admin approves unconditionally
      Then the requester sees sharedReason over GET /api/v1/studioRequests with mine=true and in headless Chromium DOM without ever receiving privateReason or deciding-admin identity while the Instance Admin sees both and the alias is freed
      And Instance Admin unconditional approval after concurrent magic-link invite redemption materializes the live Studio in PostgreSQL and surfaces both Studios in the workspace

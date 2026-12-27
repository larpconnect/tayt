Feature: Post-authentication onboarding, workspace profile editing, and AIP /api/v1 profile endpoints
  Newly authenticated users complete an accessible onboarding gate pre-filled with their Google
  display name and database-seeded pronoun quick-pick chips before entering the workspace,
  returning onboarded users bypass onboarding directly into the workspace, workspace users edit
  their profile inline or clear optional fields, and all /api/v1 profile and pronoun preset
  endpoints obey Google AIP conventions, OpenAPI 3.1 schemas, X-Trace-Id correlation, and
  fail-closed security rules through the HAProxy Front Door Proxy.

  Rule: First-time users complete onboarding in Chromium and returning onboarded users enter the workspace directly

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: First-time user completes onboarding with a pronoun quick-pick chip and multi-line background in headless Chromium
      Given authentication state is clean and the Google OIDC identity is "Alice Vane" with email "Alice.Vane@Example.org" and subject "google-sub-alice-001"
      When the visitor signs in with Google, picks pronoun chip "she/they", enters a multi-line background bio, and submits onboarding in headless Chromium
      Then headless Chromium transitions to the signed-in workspace displaying "Alice Vane", "alice.vane@example.org", pronouns "she/they", and the multi-line background
      And the authenticated session API reports OpenAPI-valid JSON with onboardingCompleted true
      And PostgreSQL persists onboarding completion, pronouns "she/they", and the multi-line background for "alice.vane@example.org"

    @tier1
    Scenario: Returning onboarded user lands directly on the signed-in workspace and can sign out cleanly
      Given authentication state is clean and "Alice Vane" with email "Alice.Vane@Example.org" and subject "google-sub-alice-001" has completed onboarding with pronouns "she/they" and a multi-line background
      When the same onboarded user signs in again in a fresh headless Chromium session
      Then headless Chromium bypasses onboarding and lands directly on the signed-in workspace displaying "Alice Vane", "alice.vane@example.org", pronouns "she/they", and the multi-line background
      And clicking Sign out from the signed-in workspace revokes the session and returns to the signed-out welcome view

  Rule: Onboarded users edit their profile inline in the workspace and clearing optional fields removes 1:0..1 rows

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: User updates display name and custom pronouns inline and clears background from the workspace
      Given authentication state is clean and "Alice Vane" with email "Alice.Vane@Example.org" and subject "google-sub-alice-001" has completed onboarding with pronouns "she/they" and a multi-line background in an active Chromium workspace
      When the user edits their profile inline to display name "Alice Mercer", custom pronouns "fae/faer", and clears their background in headless Chromium
      Then headless Chromium displays updated workspace profile "Alice Mercer", "alice.vane@example.org", pronouns "fae/faer", and omits the cleared background
      And PostgreSQL retains display name "Alice Mercer", pronouns "fae/faer", and deletes the background projection row for "alice.vane@example.org"

  Rule: Google AIP /api/v1 profile, onboarding, and pronoun preset endpoints conform to OpenAPI 3.1 through the Front Door Proxy

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Authenticated client validates pre-onboarding PATCH, idempotent onboarding replay, canonical GET, and masked pronoun updates
      Given authentication state is clean and "Alice Vane" with email "Alice.Vane@Example.org" and subject "google-sub-alice-001" is authenticated via HTTP OIDC
      When the authenticated HTTP client updates display name to "Rowan Vale" before onboarding
      Then the pre-onboarding profile PATCH returns OpenAPI-valid JSON for "Rowan Vale" with X-Trace-Id without completing onboarding
      When the authenticated HTTP client completes onboarding for "Rowan Vale" with pronouns "she/they" and a multi-line background and replays completeOnboarding
      Then both completeOnboarding responses return OpenAPI-valid JSON for "Rowan Vale" with pronouns "she/they" preserving original completeTime
      And GET profile via users/me and canonical UUIDv4 public id both return canonical resource name for "Rowan Vale" with pronouns "she/they"
      When the authenticated HTTP client patches only pronouns to "they/them" via updateMask and then clears pronouns via updateMask
      Then the masked pronoun update to "they/them" preserves the background for "Rowan Vale" and clearing pronouns deletes the database projection row

    @tier1
    Scenario: Authenticated client paginates pronoun presets and fetches single presets per AIP-131, AIP-132, and AIP-158
      Given authentication state is clean and "Alice Vane" with email "Alice.Vane@Example.org" and subject "google-sub-alice-001" is authenticated via HTTP OIDC
      When the authenticated HTTP client lists pronoun presets with pageSize 3 across all pages and fetches a single seeded preset by UUIDv7
      Then every pronoun preset response conforms to OpenAPI 3.1 with X-Trace-Id and returns all 8 seeded presets in deterministic order
      And requesting an unknown pronoun preset UUIDv7 returns OpenAPI-valid 404 while negative pageSize and malformed pageToken return OpenAPI-valid 400

  Rule: Unauthenticated, cross-user, non-same-origin, unsupported, oversized, and malformed /api/v1 requests fail closed with ProblemDetail

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier2
    Scenario: Unauthenticated, cross-user, non-same-origin, non-JSON, oversized, and invalid /api/v1 profile requests fail closed with OpenAPI-valid ProblemDetail
      Given authentication state is clean and Alice and Bob are authenticated via HTTP OIDC
      When clients send unauthenticated, cross-user, non-same-origin, non-JSON, oversized, and invalid profile requests to /api/v1 endpoints
      Then unauthenticated /api/v1 requests return OpenAPI-valid 401 problem details clearing stale cookies
      And cross-user, non-same-origin Sec-Fetch-Site, and duplicate Origin /api/v1 requests return OpenAPI-valid 403 problem details without mutating profiles
      And non-JSON Content-Type /api/v1 mutations return OpenAPI-valid 415 problem details without mutating profiles
      And oversized /api/v1 profile mutations return OpenAPI-valid 413 problem details with X-Trace-Id without mutating profiles
      And invalid blank, control-character, bidi-override, trailing-token, and unknown updateMask /api/v1 requests return OpenAPI-valid 400 problem details without mutating profiles

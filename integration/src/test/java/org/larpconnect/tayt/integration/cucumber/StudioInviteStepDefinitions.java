package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.authenticateViaHttpOidc;
import static org.larpconnect.tayt.integration.cucumber.StudioInviteApiProbeBatches.authenticateAndOnboard;
import static org.larpconnect.tayt.integration.cucumber.StudioInviteApiProbeBatches.mintInvite;
import static org.larpconnect.tayt.integration.cucumber.StudioStepAssertions.requireRecorded;

import com.google.common.collect.ImmutableList;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

/**
 * Cucumber step definitions exercising {@code INVITE_ONLY} Studio registration, Instance Admin
 * {@code /api/v1/studioInvites} mint/list/revoke contracts, non-PII {@code :inspect} status
 * precedence, atomic cross-mode redemption, duplicate-alias rollback, concurrency, and log safety.
 */
public final class StudioInviteStepDefinitions {

  private static final int CONCURRENT_REDEMPTION_WORKERS = 2;

  private boolean scenarioTouchedInviteState;
  private @Nullable OpenApiContractValidator contractValidator;
  private ProfileApiHttpSupport.@Nullable AuthenticatedHttpUser adminUser;
  private ProfileApiHttpSupport.@Nullable AuthenticatedHttpUser firstRegularUser;
  private ProfileApiHttpSupport.@Nullable AuthenticatedHttpUser secondRegularUser;
  private @Nullable String crossModeBootstrapAdminEmail;
  private @Nullable String crossModeRegularName;
  private @Nullable String crossModeRegularEmail;
  private @Nullable String crossModeRegularSubject;
  private StudioInviteApiProbeRecords.@Nullable InviteOnlyPolicyBatch inviteOnlyBatch;
  private StudioInviteApiProbeRecords.@Nullable AdminLifecycleBatch adminLifecycleBatch;
  private StudioInviteApiProbeRecords.@Nullable InspectStatusBatch inspectStatusBatch;
  private StudioInviteApiProbeRecords.@Nullable RedemptionBoundaryBatch redemptionBoundaryBatch;
  private StudioInviteApiProbeRecords.@Nullable CrossModeBatch crossModeBatch;

  /**
   * Resets OIDC stub, auth/studio/invite database tables, and default server YAML configuration so
   * zero state leaks into sibling feature suites.
   */
  @After(order = 100)
  public void cleanUpStudioInviteApiScenario() {
    if (!scenarioTouchedInviteState || !ServingStackFixture.isStarted()) {
      return;
    }
    var fixture = ServingStackFixture.acquire();
    try {
      fixture.resetOidcStub();
      ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    } finally {
      ComposeStudioConfigSupport.restoreDefaultConfigIfModified(fixture);
    }
  }

  /** Resets state and switches server YAML to INVITE_ONLY with an explicit invite-ttl duration. */
  @Given(
      "studio invite API state is clean in INVITE_ONLY mode with bootstrap admin {string} and"
          + " invite TTL {string}")
  public void cleanStateInInviteOnlyModeWithTtl(String bootstrapAdminEmail, String isoInviteTtl) {
    scenarioTouchedInviteState = true;
    var fixture = ServingStackFixture.acquire();
    resetStateAndTokens(fixture);
    ComposeStudioConfigSupport.ensureConfig(
        fixture,
        ComposeStudioConfigSupport.inviteOnlyConfig(
            bootstrapAdminEmail, Duration.parse(isoInviteTtl)));
  }

  /** Resets state and switches server YAML to INVITE_ONLY using the default invite-ttl. */
  @Given("studio invite API state is clean in INVITE_ONLY mode with bootstrap admin {string}")
  public void cleanStateInInviteOnlyMode(String bootstrapAdminEmail) {
    scenarioTouchedInviteState = true;
    var fixture = ServingStackFixture.acquire();
    resetStateAndTokens(fixture);
    ComposeStudioConfigSupport.ensureConfig(
        fixture, ComposeStudioConfigSupport.inviteOnlyConfig(bootstrapAdminEmail));
  }

  /** Authenticates and onboards one Instance Admin and one regular user via HTTP OIDC. */
  @Given(
      "invite API admin {string} with email {string} and subject {string} and regular user"
          + " {string} with email {string} and subject {string} are onboarded")
  public void adminAndRegularUserAreOnboarded(
      String adminName,
      String adminEmail,
      String adminSubject,
      String regularName,
      String regularEmail,
      String regularSubject) {
    scenarioTouchedInviteState = true;
    var fixture = ServingStackFixture.acquire();
    adminUser = authenticateAndOnboard(fixture, adminName, adminEmail, adminSubject);
    firstRegularUser = authenticateAndOnboard(fixture, regularName, regularEmail, regularSubject);
  }

  /** Authenticates and onboards one Instance Admin and two regular users via HTTP OIDC. */
  @Given(
      "invite API admin {string} with email {string} and subject {string} and regular users"
          + " {string} \\({string}, {string}\\) and {string} \\({string}, {string}\\) are"
          + " onboarded")
  public void adminAndTwoRegularUsersAreOnboarded(
      String adminName,
      String adminEmail,
      String adminSubject,
      String firstName,
      String firstEmail,
      String firstSubject,
      String secondName,
      String secondEmail,
      String secondSubject) {
    scenarioTouchedInviteState = true;
    var fixture = ServingStackFixture.acquire();
    adminUser = authenticateAndOnboard(fixture, adminName, adminEmail, adminSubject);
    firstRegularUser = authenticateAndOnboard(fixture, firstName, firstEmail, firstSubject);
    secondRegularUser = authenticateAndOnboard(fixture, secondName, secondEmail, secondSubject);
  }

  /** Onboards an Instance Admin and authenticates an un-onboarded invitee without onboarding. */
  @Given(
      "invite API admin {string} with email {string} and subject {string} is onboarded with"
          + " un-onboarded invitee {string} \\({string}, {string}\\)")
  public void adminOnboardedWithUnOnboardedInvitee(
      String adminName,
      String adminEmail,
      String adminSubject,
      String inviteeName,
      String inviteeEmail,
      String inviteeSubject) {
    scenarioTouchedInviteState = true;
    var fixture = ServingStackFixture.acquire();
    adminUser = authenticateAndOnboard(fixture, adminName, adminEmail, adminSubject);
    firstRegularUser = authenticateViaHttpOidc(fixture, inviteeName, inviteeEmail, inviteeSubject);
  }

  /** Prepares clean state and actor metadata for cross-mode ADMIN_ONLY and SELF_SERVE tests. */
  @Given(
      "studio invite API state is clean for cross-mode redemption with bootstrap admin {string}"
          + " and regular user {string} \\({string}, {string}\\)")
  public void cleanStateForCrossModeRedemption(
      String bootstrapAdminEmail, String regularName, String regularEmail, String regularSubject) {
    scenarioTouchedInviteState = true;
    resetStateAndTokens(ServingStackFixture.acquire());
    crossModeBootstrapAdminEmail = bootstrapAdminEmail;
    crossModeRegularName = regularName;
    crossModeRegularEmail = regularEmail;
    crossModeRegularSubject = regularSubject;
  }

  /** Exercises INVITE_ONLY session metadata, uninvited create, admin create, and TTL minting. */
  @When(
      "INVITE_ONLY session policy, uninvited creation, admin studio creation, and TTL invite"
          + " minting are exercised")
  public void exerciseInviteOnlyPolicyAndTtlMinting() {
    scenarioTouchedInviteState = true;
    var fixture = ServingStackFixture.acquire();
    var admin = requireRecorded(adminUser, "admin HTTP user");
    var regular = requireRecorded(firstRegularUser, "regular HTTP user");
    var regularSession = StudioApiHttpSupport.fetchSession(fixture, regular);
    var adminSession = StudioApiHttpSupport.fetchSession(fixture, admin);
    var regularCreate =
        StudioApiHttpSupport.createStudio(
            fixture, regular, "Blocked Invite Only", "blocked-invite-only", null, null);
    var adminCreate =
        StudioApiHttpSupport.createStudio(
            fixture, admin, "Admin Direct Guild", "admin-direct-guild", null, null);
    var minted = mintInvite(fixture, validator(), admin, null, "Two-min TTL");
    inviteOnlyBatch =
        new StudioInviteApiProbeRecords.InviteOnlyPolicyBatch(
            regularSession, adminSession, regularCreate, adminCreate, minted);
  }

  /** Exercises admin minting with normalization, pagination, revocations, and negative guards. */
  @When(
      "the Instance Admin exercises invite minting, pagination, revocation, and negative auth,"
          + " CSRF, media-type, and validation guards")
  public void exerciseAdminLifecycleAndNegativeGuards() {
    scenarioTouchedInviteState = true;
    adminLifecycleBatch =
        StudioInviteApiProbeBatches.executeAdminLifecycleBatch(
            ServingStackFixture.acquire(),
            validator(),
            requireRecorded(adminUser, "admin HTTP user"),
            requireRecorded(firstRegularUser, "regular HTTP user"));
  }

  /** Probes POST /api/v1/studioInvites:inspect across all 6 statuses, precedence, and errors. */
  @When(
      "authenticated users inspect usable, email-mismatched, expired, redeemed, expired-redeemed,"
          + " revoked, expired-revoked, unknown, and invalid studio invite requests")
  public void inspectAllSixStatusesAndPrecedence() {
    scenarioTouchedInviteState = true;
    inspectStatusBatch =
        StudioInviteApiProbeBatches.executeInspectBatch(
            ServingStackFixture.acquire(),
            validator(),
            requireRecorded(adminUser, "admin HTTP user"),
            requireRecorded(firstRegularUser, "Alice HTTP user"),
            requireRecorded(secondRegularUser, "Bob HTTP user"));
  }

  /** Probes pre-onboarding, mutual exclusion, terminal states, duplicate rollback, and race. */
  @When(
      "invite redemption probes exercise pre-onboarding, ownerEmail mutual exclusion, mismatch and"
          + " terminal states, duplicate-alias rollback, replay, and barrier-synchronized"
          + " concurrency")
  public void exerciseRedemptionBoundariesAndConcurrency() {
    scenarioTouchedInviteState = true;
    redemptionBoundaryBatch =
        StudioInviteApiProbeBatches.executeRedemptionBoundaryBatch(
            ServingStackFixture.acquire(),
            validator(),
            requireRecorded(adminUser, "admin HTTP user"),
            requireRecorded(firstRegularUser, "Cara HTTP user"));
  }

  /** Exercises invite redemption across ADMIN_ONLY and SELF_SERVE at max 1 owned studio quota. */
  @When(
      "invites are redeemed in ADMIN_ONLY mode and in SELF_SERVE mode at max 1 owned studio per"
          + " user")
  public void exerciseCrossModeAndQuotaExemptRedemption() {
    scenarioTouchedInviteState = true;
    crossModeBatch =
        StudioInviteApiProbeBatches.executeCrossModeBatch(
            ServingStackFixture.acquire(),
            validator(),
            requireRecorded(crossModeBootstrapAdminEmail, "bootstrap admin email"),
            requireRecorded(crossModeRegularName, "cross-mode regular display name"),
            requireRecorded(crossModeRegularEmail, "cross-mode regular email"),
            requireRecorded(crossModeRegularSubject, "cross-mode regular subject"));
  }

  /** Asserts GET /api/auth/session reports INVITE_ONLY with expected canCreateStudio flags. */
  @Then(
      "GET \\/api\\/auth\\/session reports OpenAPI-valid INVITE_ONLY policy denying the regular"
          + " user and permitting the Instance Admin")
  public void assertInviteOnlySessionPolicy() {
    var batch = requireRecorded(inviteOnlyBatch, "INVITE_ONLY policy batch");
    StudioStepAssertions.assertSessionPolicy(
        validator(), batch.regularSession(), false, "INVITE_ONLY", 3, 0, false);
    StudioStepAssertions.assertSessionPolicy(
        validator(), batch.adminSession(), true, "INVITE_ONLY", 3, 0, true);
  }

  /** Asserts regular user gets 403 while Instance Admin creates a studio with 201. */
  @Then(
      "uninvited POST \\/api\\/v1\\/studios fails with OpenAPI-valid 403 for the regular user"
          + " while the Instance Admin succeeds with 201")
  public void assertInviteOnlyCreateOutcomes() {
    var batch = requireRecorded(inviteOnlyBatch, "INVITE_ONLY policy batch");
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.regularCreate(), 403);
    StudioStepAssertions.assertValidCreatedStudio(
        validator(), batch.adminCreate(), "Admin Direct Guild", "admin-direct-guild", null, true);
  }

  /** Asserts the minted invite honors the 2-minute invite-ttl and hashed DB persistence. */
  @Then(
      "the minted invite honors the 2-minute invite-ttl and persists only its SHA-256 digest in"
          + " PostgreSQL")
  public void assertInviteTtlAndHashedDbPersistence() {
    var fixture = ServingStackFixture.acquire();
    var minted = requireRecorded(inviteOnlyBatch, "INVITE_ONLY policy batch").mintedInvite();
    assertThat(Duration.between(minted.invite().createTime(), minted.invite().expireTime()))
        .as("configured 2-minute invite-ttl duration")
        .isEqualTo(Duration.ofMinutes(2));
    assertThat(
            ComposeStudioInviteDatabaseInspector.countInvitesMatchingRawToken(
                fixture, minted.rawToken()))
        .as("matching SHA-256 digest row count")
        .isEqualTo(1);
  }

  /** Asserts minted invites persisted normalized optional fields and hashed digests in DB. */
  @Then(
      "minted invites return OpenAPI-valid 201 responses with Location headers, 43-char tokens,"
          + " normalized optional fields, and hashed database rows")
  public void assertMintedInvitesAndHashedRows() {
    var fixture = ServingStackFixture.acquire();
    var batch = requireRecorded(adminLifecycleBatch, "admin lifecycle batch");
    var normalizedRow =
        ComposeStudioInviteDatabaseInspector.inspectInviteById(
            fixture, batch.normalizedInvite().invite().inviteId());
    assertThat(normalizedRow.restrictedEmail()).isEqualTo("bob.thorne@example.org");
    assertThat(normalizedRow.label()).isEqualTo("Cohort One");
    assertThat(normalizedRow.redeemedStudioId()).isNotNull();
    var blankRow =
        ComposeStudioInviteDatabaseInspector.inspectInviteById(
            fixture, batch.blankNormalizedInvite().invite().inviteId());
    assertThat(blankRow.restrictedEmail()).isNull();
    assertThat(blankRow.label()).isNull();
    assertThat(
            ComposeStudioInviteDatabaseInspector.countInvitesMatchingRawToken(
                fixture, batch.activeInvite().rawToken()))
        .isEqualTo(1);
  }

  /** Asserts paginated GET /api/v1/studioInvites returns newest-first computed states cleanly. */
  @Then(
      "paginated GET \\/api\\/v1\\/studioInvites returns newest-first computed states without"
          + " exposing raw tokens or digests")
  public void assertPaginatedInviteList() {
    var batch = requireRecorded(adminLifecycleBatch, "admin lifecycle batch");
    var rawTokens = batch.mintedRawTokens();
    var page1 = StudioInviteStepAssertions.extractInvitePage(validator(), batch.page1(), rawTokens);
    var page2 = StudioInviteStepAssertions.extractInvitePage(validator(), batch.page2(), rawTokens);
    assertThat(page1.invites()).hasSize(2);
    assertThat(page1.nextPageToken()).isNotEmpty();
    assertThat(page2.invites()).hasSize(1);
    assertThat(page2.nextPageToken()).isEmpty();
    assertThat(page1.invites().get(0).inviteId())
        .isEqualTo(batch.activeInvite().invite().inviteId());
    assertThat(page1.invites().get(0).state()).isEqualTo("ACTIVE");
    var redeemed = page1.invites().get(1);
    assertThat(redeemed.inviteId()).isEqualTo(batch.normalizedInvite().invite().inviteId());
    assertThat(redeemed.state()).isEqualTo("REDEEMED");
    assertThat(redeemed.redeemedStudio()).isEqualTo(batch.cohortStudio().canonicalName());
    assertThat(redeemed.redeemTime()).isNotNull();
    assertThat(redeemed.redeemedStudioAlias()).isEqualTo("cohort-guild");
    assertThat(page2.invites().get(0).inviteId())
        .isEqualTo(batch.blankNormalizedInvite().invite().inviteId());
    assertThat(page2.invites().get(0).state()).isEqualTo("EXPIRED");
  }

  /** Asserts active and expired-unredeemed revokes succeed with 200 and redeemed returns 409. */
  @Then(
      "revoking active and expired unredeemed invites returns idempotent 200 while revoking a"
          + " redeemed invite returns 409")
  public void assertRevokeIdempotencyAndConflict() {
    var batch = requireRecorded(adminLifecycleBatch, "admin lifecycle batch");
    var activeId = batch.activeInvite().invite().inviteId();
    var expiredId = batch.blankNormalizedInvite().invite().inviteId();
    var firstRevoke =
        StudioInviteStepAssertions.assertValidRevokedInvite(
            validator(), batch.revokeActiveFirst(), activeId);
    var secondRevoke =
        StudioInviteStepAssertions.assertValidRevokedInvite(
            validator(), batch.revokeActiveSecond(), activeId);
    assertThat(secondRevoke.revokeTime()).isEqualTo(firstRevoke.revokeTime());
    StudioInviteStepAssertions.assertValidRevokedInvite(
        validator(), batch.revokeExpiredUnredeemed(), expiredId);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.revokeRedeemed(), 409);
  }

  /** Asserts all admin invite negative probes return OpenAPI-valid ProblemDetail responses. */
  @Then(
      "admin invite endpoints reject unauthenticated 401, missing-CSRF 403, non-admin 403,"
          + " non-JSON 415, invalid payload or non-UUIDv7 400, and unknown UUIDv7 404 requests")
  public void assertAdminInviteNegativeGuards() {
    var batch = requireRecorded(adminLifecycleBatch, "admin lifecycle batch");
    StudioInviteStepAssertions.assertAdminInviteNegativeGuards(validator(), batch);
  }

  /** Asserts all six :inspect statuses obey the strict non-PII key allowlist and PII denylist. */
  @Then(
      "all six studio invite inspect statuses conform to OpenAPI 3.1 with strict status and"
          + " expireTime keys and zero PII leakage")
  public void assertAllSixInspectStatusesNonPii() {
    var batch = requireRecorded(inspectStatusBatch, "inspect status batch");
    var piiValues = batch.forbiddenPiiValues();
    var usableExpire =
        StudioInviteStepAssertions.assertValidInspectResponse(
            validator(), batch.usableResp(), "USABLE", piiValues);
    assertThat(usableExpire).isNotNull();
    StudioInviteStepAssertions.assertValidInspectResponse(
        validator(), batch.emailMismatchResp(), "EMAIL_MISMATCH", piiValues);
    StudioInviteStepAssertions.assertValidInspectResponse(
        validator(), batch.expiredResp(), "EXPIRED", piiValues);
    StudioInviteStepAssertions.assertValidInspectResponse(
        validator(), batch.alreadyRedeemedResp(), "ALREADY_REDEEMED", piiValues);
    StudioInviteStepAssertions.assertValidInspectResponse(
        validator(), batch.revokedResp(), "REVOKED", piiValues);
    StudioInviteStepAssertions.assertValidInspectResponse(
        validator(), batch.invalidTokenResp(), "INVALID_TOKEN", piiValues);
    StudioInviteStepAssertions.assertValidInspectResponse(
        validator(), batch.shortTokenInspectResp(), "INVALID_TOKEN", piiValues);
  }

  /** Asserts ALREADY_REDEEMED and REVOKED beat EXPIRED and negative :inspect probes fail closed. */
  @Then(
      "studio invite inspect preserves ALREADY_REDEEMED and REVOKED precedence over EXPIRED and"
          + " rejects 401, 403, and 400 error probes")
  public void assertInspectPrecedenceAndErrorProbes() {
    var batch = requireRecorded(inspectStatusBatch, "inspect status batch");
    var piiValues = batch.forbiddenPiiValues();
    StudioInviteStepAssertions.assertValidInspectResponse(
        validator(), batch.expiredRedeemedResp(), "ALREADY_REDEEMED", piiValues);
    StudioInviteStepAssertions.assertValidInspectResponse(
        validator(), batch.expiredRevokedResp(), "REVOKED", piiValues);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.unauthInspect(), 401);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.noCsrfInspect(), 403);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.blankTokenInspect(), 400);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.missingFieldInspect(), 400);
  }

  /** Asserts pre-onboarding 403 and duplicate-alias 409 leave the invite usable for clean retry. */
  @Then(
      "pre-onboarding 403 and duplicate-alias 409 leave the invite unredeemed until a clean retry"
          + " succeeds with 201")
  public void assertPreOnboardingAndDuplicateAliasRollback() {
    var batch = requireRecorded(redemptionBoundaryBatch, "redemption boundary batch");
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.preOnboardingResp(), 403);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.duplicateAliasResp(), 409);
    StudioInviteStepAssertions.assertValidInspectResponse(
        validator(), batch.inspectAfterRollback(), "USABLE", ImmutableList.of());
    StudioStepAssertions.assertValidCreatedStudio(
        validator(), batch.retrySuccessResp(), "Cara Studio", "cara-studio", null, true);
  }

  /** Asserts mutual exclusion 400, mismatch 403, unknown 404, and terminal-state 409 errors. */
  @Then(
      "combined inviteToken with ownerEmail returns 400, email mismatch returns 403, unknown token"
          + " returns 404, and expired, revoked, and replay redemptions return 409")
  public void assertRedemptionErrorGuards() {
    var batch = requireRecorded(redemptionBoundaryBatch, "redemption boundary batch");
    StudioStepAssertions.assertStudioProblemResponse(
        validator(), batch.combinedTokenAndOwnerEmailResp(), 400);
    StudioStepAssertions.assertStudioProblemResponse(
        validator(), batch.malformedTokenRedeemResp(), 400);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.emailMismatchResp(), 403);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.unknownTokenResp(), 404);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.expiredRedeemResp(), 409);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.revokedRedeemResp(), 409);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.replayResp(), 409);
    StudioInviteStepAssertions.assertUnverifiedEmailDenied(
        ServingStackFixture.acquire(), validator(), batch);
  }

  /** Asserts barrier-synchronized concurrent invite redemption yields 1x 201 and (N-1)x 409. */
  @Then(
      "barrier-synchronized concurrent invite redemption returns exactly one 201 and remaining 409"
          + " responses")
  public void assertConcurrentSingleUseOutcome() {
    var batch = requireRecorded(redemptionBoundaryBatch, "redemption boundary batch");
    StudioInviteStepAssertions.assertConcurrentRedemptionOutcome(
        validator(), batch.concurrentResponses(), CONCURRENT_REDEMPTION_WORKERS);
  }

  /** Asserts cross-mode quota-exempt redemption and post-redemption natural ownedStudioCount. */
  @Then(
      "invite redemption succeeds with 201 in ADMIN_ONLY and while at SELF_SERVE quota and"
          + " increments ownedStudioCount so subsequent uninvited SELF_SERVE creation returns 409")
  public void assertCrossModeQuotaExemptionAndCounting() {
    var batch = requireRecorded(crossModeBatch, "cross-mode batch");
    StudioInviteStepAssertions.assertCrossModeQuotaOutcome(validator(), batch);
  }

  /** Asserts zero raw invite tokens leaked into server ECS stdout, server stderr, or HAProxy. */
  @Then("server ECS logs, server stderr, and HAProxy logs contain zero raw invite tokens")
  public void assertZeroRawInviteTokensInServerAndProxyLogs() {
    var rawTokens = collectMintedRawTokens();
    assertThat(rawTokens).as("recorded raw invite tokens to audit").isNotEmpty();
    StudioInviteStepAssertions.assertNoTokenLeakageInLogs(ServingStackFixture.acquire(), rawTokens);
  }

  private ImmutableList<String> collectMintedRawTokens() {
    var tokens = ImmutableList.<String>builder();
    if (inviteOnlyBatch != null) {
      tokens.addAll(inviteOnlyBatch.mintedRawTokens());
    }
    if (adminLifecycleBatch != null) {
      tokens.addAll(adminLifecycleBatch.mintedRawTokens());
    }
    if (inspectStatusBatch != null) {
      tokens.addAll(inspectStatusBatch.mintedRawTokens());
    }
    if (redemptionBoundaryBatch != null) {
      tokens.addAll(redemptionBoundaryBatch.mintedRawTokens());
    }
    if (crossModeBatch != null) {
      tokens.addAll(crossModeBatch.mintedRawTokens());
    }
    return tokens.build();
  }

  private void resetStateAndTokens(ServingStackFixture fixture) {
    inviteOnlyBatch = null;
    adminLifecycleBatch = null;
    inspectStatusBatch = null;
    redemptionBoundaryBatch = null;
    crossModeBatch = null;
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
  }

  private OpenApiContractValidator validator() {
    if (contractValidator == null) {
      contractValidator = OpenApiContractValidator.fromDefaultClasspath();
    }
    return contractValidator;
  }
}

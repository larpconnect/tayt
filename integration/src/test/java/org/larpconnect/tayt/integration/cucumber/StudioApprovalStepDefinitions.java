package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.authenticateViaHttpOidc;
import static org.larpconnect.tayt.integration.cucumber.StudioStepAssertions.requireRecorded;

import com.google.common.collect.ImmutableList;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

/**
 * Cucumber step definitions verifying end-to-end {@code ADMIN_APPROVAL} Studio onboarding over HTTP
 * and headless Chromium behind HAProxy and Caddy: session capability metadata, direct-create
 * blocking, cross-table {@code reserved_studio_aliases} reservation, {@code
 * max-open-requests-per-user} and combined ownership caps, requester {@code :cancel} release,
 * Instance Admin dual-reason {@code :reject} privacy across HTTP/DOM/logs, and unconditional {@code
 * :approve} after concurrent {@code #invite=} magic-link redemption.
 */
public final class StudioApprovalStepDefinitions {

  private static final Duration BROWSER_TIMEOUT = Duration.ofSeconds(30);

  private boolean scenarioTouchedApprovalState;
  private @Nullable OpenApiContractValidator contractValidator;
  private @Nullable String bootstrapAdminEmail;
  private ProfileApiHttpSupport.@Nullable AuthenticatedHttpUser adminUser;
  private ProfileApiHttpSupport.@Nullable AuthenticatedHttpUser aliceUser;
  private ProfileApiHttpSupport.@Nullable AuthenticatedHttpUser bobUser;
  private ProfileApiHttpSupport.@Nullable AuthenticatedHttpUser unOnboardedCara;
  private @Nullable HttpProbeResponse aliceInitialSession;
  private @Nullable HttpProbeResponse caraInitialSession;
  private @Nullable HttpProbeResponse adminInitialSession;
  private @Nullable HttpProbeResponse aliceUninvitedDirectCreate;
  private StudioRequestApiProbeBatches.@Nullable NegativeGuardBatch negativeGuardBatch;
  private StudioRequestApiProbeBatches.@Nullable QuotaAndAliasBatch quotaAndAliasBatch;
  private StudioApprovalBrowserFlows.@Nullable ModerationBrowserJourney moderationBrowserJourney;

  /** Resets OIDC stub, auth/studio/invite/request tables, and restores default server YAML. */
  @After(order = 100)
  public void cleanUpStudioApprovalScenario() {
    if (!scenarioTouchedApprovalState || !ServingStackFixture.isStarted()) {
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

  /**
   * Configures server YAML in ADMIN_APPROVAL mode with explicit ownership and open-request caps.
   */
  @Given(
      "studio approval state is clean in ADMIN_APPROVAL mode with bootstrap admin {string}, max"
          + " {int} owned studios, and max {int} open request per user")
  public void cleanApprovalStateInAdminApprovalMode(
      String adminEmail, int maxOwnedStudios, int maxOpenRequests) {
    scenarioTouchedApprovalState = true;
    bootstrapAdminEmail = adminEmail;
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    ComposeStudioConfigSupport.ensureConfig(
        fixture,
        ComposeStudioConfigSupport.adminApprovalConfig(
            adminEmail, maxOwnedStudios, maxOpenRequests));
  }

  /** Seeds Instance Admin, two onboarded regular users, and one un-onboarded user via HTTP OIDC. */
  @Given(
      "studio approval personas are authenticated with onboarded admin {string} and regular users"
          + " {string} and {string} plus un-onboarded user {string}")
  public void studioApprovalPersonasAreAuthenticated(
      String adminEmail, String aliceEmail, String bobEmail, String caraEmail) {
    scenarioTouchedApprovalState = true;
    var fixture = ServingStackFixture.acquire();
    var admin =
        authenticateViaHttpOidc(fixture, "Ops Director", adminEmail, "google-sub-approval-ops-01");
    StudioApiHttpSupport.completeOnboardingViaHttp(fixture, admin, "Ops Director");
    var alice =
        authenticateViaHttpOidc(fixture, "Alice Vane", aliceEmail, "google-sub-approval-alice-01");
    StudioApiHttpSupport.completeOnboardingViaHttp(fixture, alice, "Alice Vane");
    var bob =
        authenticateViaHttpOidc(fixture, "Bob Thorne", bobEmail, "google-sub-approval-bob-01");
    StudioApiHttpSupport.completeOnboardingViaHttp(fixture, bob, "Bob Thorne");
    adminUser = admin;
    aliceUser = alice;
    bobUser = bob;
    unOnboardedCara =
        authenticateViaHttpOidc(fixture, "Cara Lin", caraEmail, "google-sub-approval-cara-01");
  }

  /** Exercises ADMIN_APPROVAL session policy, negative guards, caps, cross-table alias, cancel. */
  @When(
      "ADMIN_APPROVAL session policy, direct-create denial, negative guards, concurrent"
          + " open-request cap, cross-table pending alias reservation, cancellation, and combined"
          + " ownership caps are exercised")
  public void exerciseAdminApprovalApiQuotasAndCrossTableAliases() {
    var fixture = ServingStackFixture.acquire();
    var admin = requireRecorded(adminUser, "admin HTTP user");
    var alice = requireRecorded(aliceUser, "Alice HTTP user");
    var cara = requireRecorded(unOnboardedCara, "Cara HTTP user");
    aliceInitialSession = StudioApiHttpSupport.fetchSession(fixture, alice);
    caraInitialSession = StudioApiHttpSupport.fetchSession(fixture, cara);
    adminInitialSession = StudioApiHttpSupport.fetchSession(fixture, admin);
    aliceUninvitedDirectCreate =
        StudioApiHttpSupport.createStudio(
            fixture, alice, "Blocked Direct Studio", "blocked-direct-studio", null, null);
    negativeGuardBatch =
        StudioRequestApiProbeBatches.runNegativeGuards(fixture, admin, alice, cara);
    var bob = requireRecorded(bobUser, "Bob HTTP user");
    quotaAndAliasBatch =
        StudioRequestApiProbeBatches.runQuotaReservationAndCancelFlow(
            fixture,
            validator(),
            requireRecorded(bootstrapAdminEmail, "bootstrap admin email"),
            admin,
            alice,
            bob);
  }

  /**
   * Runs the full headless Chromium requester + Instance Admin dual-reason reject + approve flow.
   */
  @When(
      "a regular user submits a studio request in headless Chromium, the Instance Admin rejects it"
          + " with shared and private reasons, the user reuses the freed alias alongside a magic"
          + " link invite redemption, and the Instance Admin approves unconditionally")
  public void exerciseChromiumModerationDualReasonRejectAndUnconditionalApprove() {
    scenarioTouchedApprovalState = true;
    moderationBrowserJourney =
        StudioApprovalBrowserFlows.runFullModerationAndInviteApprovalJourney(
            ServingStackFixture.acquire(),
            validator(),
            requireRecorded(bootstrapAdminEmail, "bootstrap admin email"),
            BROWSER_TIMEOUT);
  }

  /** Asserts ADMIN_APPROVAL session flags, 403 direct create, and all negative API guards. */
  @Then(
      "GET \\/api\\/auth\\/session reports ADMIN_APPROVAL capabilities and uninvited POST"
          + " \\/api\\/v1\\/studios plus negative \\/api\\/v1\\/studioRequests guards fail closed"
          + " with OpenAPI-valid ProblemDetail responses")
  public void assertAdminApprovalSessionPolicyAndNegativeGuards() {
    var v = validator();
    StudioStepAssertions.assertSessionPolicyWithRequests(
        v,
        requireRecorded(aliceInitialSession, "Alice initial session"),
        false,
        "ADMIN_APPROVAL",
        2,
        0,
        false,
        1,
        0,
        true);
    StudioStepAssertions.assertSessionPolicyWithRequests(
        v,
        requireRecorded(caraInitialSession, "Cara un-onboarded session"),
        false,
        "ADMIN_APPROVAL",
        2,
        0,
        false,
        1,
        0,
        false);
    StudioStepAssertions.assertSessionPolicyWithRequests(
        v,
        requireRecorded(adminInitialSession, "Admin initial session"),
        true,
        "ADMIN_APPROVAL",
        2,
        0,
        true,
        1,
        0,
        false);
    StudioStepAssertions.assertStudioProblemResponse(
        v, requireRecorded(aliceUninvitedDirectCreate, "uninvited direct create"), 403);
    StudioRequestStepAssertions.assertNegativeGuardBatch(
        v, requireRecorded(negativeGuardBatch, "negative guard batch"));
  }

  /** Asserts cross-table pending alias reservation, cancel release, and combined ownership caps. */
  @Then(
      "pending studio requests reserve aliases across POST \\/api\\/v1\\/studioRequests and POST"
          + " \\/api\\/v1\\/studios without burning invites, cancellation releases the alias and"
          + " open slot, and combined owned-plus-open caps enforce 409")
  public void assertCrossTableAliasReservationCancelReleaseAndCombinedCaps() {
    var v = validator();
    var batch = requireRecorded(quotaAndAliasBatch, "quota and alias batch");
    StudioStepAssertions.assertSessionPolicyWithRequests(
        v, batch.sessionWithOpenSlotUsed(), false, "ADMIN_APPROVAL", 2, 0, false, 1, 1, false);
    StudioRequestStepAssertions.assertValidCancelledStudioRequest(
        v, batch.cancelRaceWinner(), batch.raceWinner().requestId(), batch.raceWinner().alias());
    assertPendingAliasCrossTableConflicts(v, batch.pendingAliasConflicts());
    assertCancelReleaseAndReuse(v, batch.aliceLantern().requestId(), batch.cancelAndReuse());
    assertCombinedOwnershipCapAndPagination(v, batch.combinedQuota());
    StudioInviteStepAssertions.assertNoTokenLeakageInLogs(
        ServingStackFixture.acquire(),
        ImmutableList.of(batch.pendingAliasConflicts().mintedRawInviteToken()));
  }

  /** Asserts dual-reason :reject privacy across HTTP, Chromium DOM, and ECS/proxy logs. */
  @Then(
      "the requester sees sharedReason over GET \\/api\\/v1\\/studioRequests with mine=true and in"
          + " headless Chromium DOM without ever receiving privateReason or deciding-admin identity"
          + " while the Instance Admin sees both and the alias is freed")
  public void assertDualReasonRejectionPrivacyOverHttpDomAndLogs() {
    var v = validator();
    var journey = requireRecorded(moderationBrowserJourney, "moderation browser journey");
    assertThat(journey.firstSubmission().derivedAlias()).isEqualTo("lantern-guild");
    assertThat(journey.firstSubmission().updatedWorkspace().hasRequestStudioToggle()).isFalse();
    var adminEmail = requireRecorded(bootstrapAdminEmail, "bootstrap admin email");
    var adminHttpPage =
        StudioRequestStepAssertions.extractAdminPage(v, journey.adminQueueAfterRejectResponse());
    assertThat(adminHttpPage.requests())
        .anySatisfy(req -> {
          assertThat(req.requestId().toString()).isEqualTo(journey.firstRequestId());
          assertThat(req.state()).isEqualTo("REJECTED");
          assertThat(req.sharedRejectionReason())
              .isEqualTo(StudioApprovalBrowserFlows.SHARED_REJECTION_REASON);
          assertThat(req.privateRejectionReason())
              .isEqualTo(StudioApprovalBrowserFlows.PRIVATE_REJECTION_REASON);
          assertThat(req.decidedByEmail()).isEqualTo(adminEmail);
        });
    assertThat(journey.adminAfterRejectPanel().severeConsoleErrors()).isEmpty();
    assertThat(journey.adminAfterRejectPanel().requests())
        .anySatisfy(card -> {
          assertThat(card.requestId()).isEqualTo(journey.firstRequestId());
          assertThat(card.state()).isEqualTo("REJECTED");
          assertThat(card.sharedRejectionReason())
              .isEqualTo(StudioApprovalBrowserFlows.SHARED_REJECTION_REASON);
          assertThat(card.hasPrivateAdminNoteBadge()).isTrue();
          assertThat(card.privateRejectionReason())
              .isEqualTo(StudioApprovalBrowserFlows.PRIVATE_REJECTION_REASON);
          assertThat(card.decidedByText()).contains(adminEmail);
        });
    assertRequesterHttpAndDomPrivacy(v, journey, adminEmail);
  }

  /** Asserts unconditional :approve after concurrent invite redemption materializes the Studio. */
  @Then(
      "Instance Admin unconditional approval after concurrent magic-link invite redemption"
          + " materializes the live Studio in PostgreSQL and surfaces both Studios in the"
          + " workspace")
  public void assertUnconditionalApprovalMaterializesStudioAfterInviteRedemption() {
    var journey = requireRecorded(moderationBrowserJourney, "moderation browser journey");
    var adminEmail = requireRecorded(bootstrapAdminEmail, "bootstrap admin email");
    assertThat(journey.adminAfterApprovePanel().severeConsoleErrors()).isEmpty();
    assertThat(journey.adminAfterApprovePanel().requests())
        .anySatisfy(card -> {
          assertThat(card.requestId()).isEqualTo(journey.secondRequestId());
          assertThat(card.state()).isEqualTo("APPROVED");
          assertThat(card.approvedStudioAlias()).isEqualTo("lantern-guild");
          assertThat(card.decidedByText()).contains(adminEmail);
        });
    var fin = journey.finalVerification();
    assertThat(fin.aliasReservedForApprovedStudio()).isTrue();
    var v = validator();
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        v, fin.studioByAliasResponse(), 200, StudioStepAssertions.JSON_MEDIA_TYPE);
    var approvedStudio =
        StudioStepAssertions.parseStudioPayload(fin.studioByAliasResponse().body());
    assertThat(approvedStudio.displayName()).isEqualTo("Lantern Guild Troupe");
    assertThat(approvedStudio.alias()).isEqualTo("lantern-guild");
    assertThat(approvedStudio.description()).isEqualTo("Full troupe chamber larps");
    assertThat(approvedStudio.viewerIsStudioAdmin()).isTrue();
    var mineStudios = StudioStepAssertions.extractStudioPage(v, fin.elenaMineStudiosResponse());
    assertThat(mineStudios.studios())
        .extracting(StudioStepAssertions.StudioWireSnapshot::alias)
        .containsExactlyInAnyOrder("starlight-sidecar", "lantern-guild");
    StudioRequestStepAssertions.assertFinalApprovedStudioWorkspaceAndLogs(v, journey, adminEmail);
  }

  private static void assertPendingAliasCrossTableConflicts(
      OpenApiContractValidator validator,
      StudioRequestApiProbeBatches.PendingAliasConflictProbes conflicts) {
    assertThat(conflicts.aliasReservedWhilePending()).isTrue();
    StudioStepAssertions.assertStudioProblemResponse(
        validator, conflicts.bobDuplicateRequest(), 409);
    StudioStepAssertions.assertStudioProblemResponse(
        validator, conflicts.adminDuplicateDirectCreate(), 409);
    StudioStepAssertions.assertStudioProblemResponse(
        validator, conflicts.inviteDuplicateCreate(), 409);
    assertThat(conflicts.inviteAfterConflict().redeemedStudioId())
        .as("pending-alias 409 must roll back without burning the studio invite")
        .isNull();
    StudioStepAssertions.assertStudioProblemResponse(
        validator, conflicts.bobForbiddenCancel(), 403);
  }

  private static void assertCancelReleaseAndReuse(
      OpenApiContractValidator validator,
      UUID aliceLanternId,
      StudioRequestApiProbeBatches.CancelAndReuseProbes cancelAndReuse) {
    StudioRequestStepAssertions.assertValidCancelledStudioRequest(
        validator,
        cancelAndReuse.aliceCancelResponse(),
        aliceLanternId,
        StudioRequestApiProbeBatches.RESERVED_LANTERN_ALIAS);
    StudioStepAssertions.assertStudioProblemResponse(
        validator, cancelAndReuse.aliceDoubleCancelResponse(), 409);
    assertThat(cancelAndReuse.aliasReservedAfterCancel()).isFalse();
    assertThat(cancelAndReuse.historicalRequestRowsForAlias()).isEqualTo(1);
    StudioStepAssertions.assertSessionPolicyWithRequests(
        validator,
        cancelAndReuse.aliceSessionAfterCancel(),
        false,
        "ADMIN_APPROVAL",
        2,
        0,
        false,
        1,
        0,
        true);
    assertThat(cancelAndReuse.bobReclaimedRequest().state()).isEqualTo("PENDING");
    assertThat(cancelAndReuse.bobReclaimedRequest().alias())
        .isEqualTo(StudioRequestApiProbeBatches.RESERVED_LANTERN_ALIAS);
  }

  private static void assertCombinedOwnershipCapAndPagination(
      OpenApiContractValidator validator,
      StudioRequestApiProbeBatches.CombinedOwnershipCapProbes combined) {
    StudioStepAssertions.assertValidCreatedStudio(
        validator,
        combined.delegatedStudioCreate(),
        "Alice Owned One",
        "alice-owned-one",
        null,
        false);
    StudioStepAssertions.assertSessionPolicyWithRequests(
        validator,
        combined.sessionWithOneOwned(),
        false,
        "ADMIN_APPROVAL",
        2,
        1,
        false,
        1,
        0,
        true);
    StudioRequestStepAssertions.assertValidCreatedStudioRequest(
        validator,
        combined.aliceSecondSlotRequest(),
        "Alice Pending Two",
        "alice-pending-two",
        null,
        null);
    StudioStepAssertions.assertSessionPolicyWithRequests(
        validator,
        combined.sessionAtCombinedCap(),
        false,
        "ADMIN_APPROVAL",
        2,
        1,
        false,
        2,
        1,
        false);
    StudioStepAssertions.assertStudioProblemResponse(
        validator, combined.overCombinedCapRequest(), 409);
    var alicePage =
        StudioRequestStepAssertions.extractRequesterPage(
            validator, combined.aliceMinePage1(), ImmutableList.of("ops@example.org"));
    assertThat(alicePage.requests()).hasSize(2);
    assertThat(alicePage.nextPageToken()).isNotEmpty();
    var adminPending =
        StudioRequestStepAssertions.extractAdminPage(validator, combined.adminFilteredPending());
    assertThat(adminPending.requests())
        .allSatisfy(item -> assertThat(item.state()).isEqualTo("PENDING"));
  }

  private static void assertRequesterHttpAndDomPrivacy(
      OpenApiContractValidator validator,
      StudioApprovalBrowserFlows.ModerationBrowserJourney journey,
      String adminEmail) {
    var forbidden =
        ImmutableList.of(
            StudioApprovalBrowserFlows.PRIVATE_REJECTION_REASON,
            "SECRET-MOD-TICKET-4242",
            adminEmail);
    var requesterHttpPage =
        StudioRequestStepAssertions.extractRequesterPage(
            validator, journey.elenaMineAfterRejectResponse(), forbidden);
    assertThat(requesterHttpPage.requests()).hasSize(1);
    var rejectedHttp = requesterHttpPage.requests().getFirst();
    assertThat(rejectedHttp.state()).isEqualTo("REJECTED");
    assertThat(rejectedHttp.sharedRejectionReason())
        .isEqualTo(StudioApprovalBrowserFlows.SHARED_REJECTION_REASON);
    var dom = journey.reuseAndInvite().afterRejectDom();
    assertThat(dom.studiosWorkspace().severeConsoleErrors()).isEmpty();
    assertThat(dom.hasRequestStudioToggle()).isTrue();
    assertThat(dom.hasAdminRequestsPanel()).isFalse();
    assertThat(dom.hasAdminModerationDomElements()).isFalse();
    assertThat(dom.requests())
        .anySatisfy(card -> {
          assertThat(card.requestId()).isEqualTo(journey.firstRequestId());
          assertThat(card.state()).isEqualTo("REJECTED");
          assertThat(card.sharedRejectionReason())
              .isEqualTo(StudioApprovalBrowserFlows.SHARED_REJECTION_REASON);
          assertThat(card.hasCancelButton()).isFalse();
        });
    assertThat(dom.pageSource())
        .doesNotContain("SECRET-MOD-TICKET-4242")
        .doesNotContain(StudioApprovalBrowserFlows.PRIVATE_REJECTION_REASON)
        .doesNotContain(adminEmail);
  }

  private OpenApiContractValidator validator() {
    if (contractValidator == null) {
      contractValidator = OpenApiContractValidator.fromDefaultClasspath();
    }
    return contractValidator;
  }
}

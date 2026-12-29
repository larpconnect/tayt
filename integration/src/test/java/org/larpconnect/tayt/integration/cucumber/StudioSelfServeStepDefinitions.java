package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.authenticateViaHttpOidc;
import static org.larpconnect.tayt.integration.cucumber.StudioStepAssertions.requireRecorded;

import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

/**
 * Cucumber step definitions exercising {@code SELF_SERVE} Studio registration with mounted YAML
 * quota limits, onboarding gate, live alias auto-derivation, CSRF and alias validation, cursor
 * pagination, dual UUIDv4/alias lookup, concurrent quota locking, and workspace quota UI.
 */
public final class StudioSelfServeStepDefinitions {

  private static final Duration BROWSER_TIMEOUT = Duration.ofSeconds(30);
  private static final String SELF_SERVE_STUDIO_DESCRIPTION = "Northwest chamber larps";
  private static final String SECOND_STUDIO_DISPLAY_NAME = "Cobalt Guild";
  private static final String SECOND_STUDIO_ALIAS = "cobalt-guild";
  private static final String BOB_STUDIO_DISPLAY_NAME = "Amber Circle";
  private static final String BOB_STUDIO_ALIAS = "amber-circle";
  private static final int EXPECTED_INVALID_PAYLOAD_PROBE_COUNT = 5;

  private ComposeAuthBrowserSupport.@Nullable ActiveAuthBrowserSession activeBrowserSession;
  private ProfileApiHttpSupport.@Nullable AuthenticatedHttpUser regularHttpUser;
  private @Nullable String regularUserSubject;
  private @Nullable HttpProbeResponse rejectedCreateResponse;
  private ComposeStudioBrowserSupport.@Nullable StudioCreationBrowserOutcome
      selfServeBrowserOutcome;
  private StudioApiHttpSupport.@Nullable SelfServeProbeBatch selfServeBatch;
  private @Nullable UUID createdSecondStudioPublicId;
  private @Nullable String firstSelfServeAlias;
  private @Nullable String firstSelfServeDisplayName;
  private @Nullable OpenApiContractValidator contractValidator;

  /** Closes browser sessions, resets OIDC stub, and restores default server YAML config. */
  @After
  public void cleanUpSelfServeScenario() {
    closeActiveBrowserSession();
    if (ServingStackFixture.isStarted()) {
      var fixture = ServingStackFixture.acquire();
      fixture.resetOidcStub();
      ComposeStudioConfigSupport.restoreDefaultConfigIfModified(fixture);
    }
  }

  /** Resets auth/studio tables and switches server YAML to SELF_SERVE with max owned studios. */
  @Given(
      "authentication state is clean and server studio configuration is in SELF_SERVE mode with"
          + " max {int} owned studios per user")
  public void cleanStateAndSelfServeConfig(int maxOwnedStudios) {
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    ComposeStudioConfigSupport.ensureConfig(
        fixture, ComposeStudioConfigSupport.selfServeConfig(maxOwnedStudios));
  }

  /** Authenticates an un-onboarded studio user via HTTP OIDC. */
  @Given(
      "un-onboarded studio user {string} with email {string} and subject {string} is authenticated"
          + " via HTTP OIDC")
  public void unOnboardedStudioUserAuthenticatedViaHttp(
      String displayName, String email, String subject) {
    regularUserSubject = subject;
    regularHttpUser =
        authenticateViaHttpOidc(ServingStackFixture.acquire(), displayName, email, subject);
  }

  /** Attempts POST /api/v1/studios for the currently authenticated un-onboarded user. */
  @When("the un-onboarded studio user attempts to create a studio via API")
  public void unOnboardedStudioUserAttemptsCreate() {
    var fixture = ServingStackFixture.acquire();
    var user = requireRecorded(regularHttpUser, "un-onboarded HTTP user");
    var sessionResp = StudioApiHttpSupport.fetchSession(fixture, user);
    StudioStepAssertions.assertSessionPolicy(
        validator(), sessionResp, false, "SELF_SERVE", 2, 0, false);
    rejectedCreateResponse =
        StudioApiHttpSupport.createStudio(
            fixture, user, "Premature Studio", "premature-studio", null, null);
  }

  /** Completes onboarding and creates the first self-serve Studio via headless Chromium UI. */
  @When("{string} completes onboarding and creates studio {string} via headless Chromium")
  public void userCompletesOnboardingAndCreatesFirstSelfServeStudio(
      String displayName, String studioDisplayName) {
    var fixture = ServingStackFixture.acquire();
    var user = requireRecorded(regularHttpUser, "regular HTTP user");
    firstSelfServeDisplayName = studioDisplayName;
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            requireRecorded(regularUserSubject, "regular subject"),
            user.email(),
            displayName,
            true,
            false));
    var browser = ComposeBrowserSupport.acquire(fixture);
    closeActiveBrowserSession();
    activeBrowserSession =
        ComposeAuthBrowserSupport.openAndSignInExpectingOnboarding(browser, BROWSER_TIMEOUT);
    ComposeProfileBrowserSupport.completeOnboarding(
        activeBrowserSession, null, "she/they", null, null, BROWSER_TIMEOUT);
    var initial =
        ComposeStudioBrowserSupport.awaitAndCaptureWorkspaceStudios(
            activeBrowserSession.driver(), BROWSER_TIMEOUT);
    assertThat(initial.hasInstanceAdminBadge()).isFalse();
    assertThat(initial.registrationStatusText())
        .isEqualTo("Self-serve studio creation is open: 0 of 2 studios used.");
    selfServeBrowserOutcome =
        ComposeStudioBrowserSupport.openCreateFormAndSubmit(
            activeBrowserSession.driver(),
            studioDisplayName,
            null,
            SELF_SERVE_STUDIO_DESCRIPTION,
            null,
            BROWSER_TIMEOUT);
    firstSelfServeAlias = selfServeBrowserOutcome.derivedAlias();
  }

  /** Executes comprehensive SELF_SERVE HTTP probes: CSRF, aliases, payloads, pagination, quota. */
  @When(
      "clients probe missing CSRF, invalid non-UUID aliases, empty ownerEmail and C1\\/bidi control"
          + " characters, duplicate alias, ownerEmail escalation, second studio creation, directory"
          + " pagination, dual lookup, and quota exhaustion")
  public void clientsProbeSelfServeApiContractsAndQuota() {
    var fixture = ServingStackFixture.acquire();
    var alice = requireRecorded(regularHttpUser, "Alice HTTP user");
    var existingAlias = requireRecorded(firstSelfServeAlias, "first self-serve alias");
    var bob = authenticateAndOnboardBob(fixture);
    selfServeBatch = executeSelfServeBatch(fixture, alice, bob, existingAlias);
  }

  /** Verifies rejected POST /api/v1/studios returned OpenAPI-valid ProblemDetail with status. */
  @Then("the rejected studio creation fails closed with OpenAPI-valid status {int} problem details")
  public void rejectedStudioCreationReturnsExpectedStatus(int expectedStatus) {
    StudioStepAssertions.assertStudioProblemResponse(
        validator(),
        requireRecorded(rejectedCreateResponse, "rejected studio creation response"),
        expectedStatus);
  }

  /** Verifies Chromium auto-derived alias, omitted ownerEmail, listed studio, and updated quota. */
  @Then(
      "headless Chromium auto-derives alias {string}, lists the new studio, and updates quota"
          + " status to 1 of 2 studios used")
  public void chromiumDerivedAliasListedStudioAndUpdatedQuota(String expectedAlias) {
    var outcome = requireRecorded(selfServeBrowserOutcome, "self-serve browser outcome");
    assertThat(outcome.hadOwnerEmailInput()).isFalse();
    assertThat(outcome.derivedAlias()).isEqualTo(expectedAlias);
    assertThat(outcome.updatedWorkspace().registrationStatusText())
        .isEqualTo("Self-serve studio creation is open: 1 of 2 studios used.");
    StudioStepAssertions.assertWorkspaceStudioCardPresent(
        outcome.updatedWorkspace(),
        requireRecorded(firstSelfServeDisplayName, "first self-serve studio display name"),
        expectedAlias,
        SELF_SERVE_STUDIO_DESCRIPTION);
  }

  /** Asserts all negative SELF_SERVE studio probes returned OpenAPI-valid ProblemDetail errors. */
  @Then(
      "unauthenticated, missing-CSRF, ownerEmail-escalation, invalid-alias, empty-ownerEmail,"
          + " control-character, duplicate-alias, and quota-exceeded studio requests return"
          + " OpenAPI-valid ProblemDetail responses")
  public void selfServeNegativeProbesReturnValidProblemDetails() {
    var batch = requireRecorded(selfServeBatch, "self-serve probe batch");
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.unauthList(), 401);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.unauthCreate(), 401);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.missingCsrfCreate(), 403);
    StudioStepAssertions.assertStudioProblemResponse(
        validator(), batch.ownerEmailEscalation(), 403);
    assertThat(batch.invalidAliasResponses()).hasSize(4);
    for (var invalidAliasResp : batch.invalidAliasResponses()) {
      StudioStepAssertions.assertStudioProblemResponse(validator(), invalidAliasResp, 400);
    }
    assertThat(batch.invalidPayloadResponses()).hasSize(EXPECTED_INVALID_PAYLOAD_PROBE_COUNT);
    for (var invalidPayloadResp : batch.invalidPayloadResponses()) {
      StudioStepAssertions.assertStudioProblemResponse(validator(), invalidPayloadResp, 400);
    }
    StudioStepAssertions.assertStudioProblemResponse(
        validator(), batch.duplicateAliasResponse(), 409);
    StudioStepAssertions.assertStudioProblemResponse(validator(), batch.quotaExceededCreate(), 409);
  }

  /** Asserts directory pagination, mine=true, dual lookup, UUIDv7/404 guards, and concurrent ok. */
  @Then(
      "paginated GET \\/api\\/v1\\/studios, mine=true filtering, dual UUIDv4 public id or alias"
          + " lookups, and concurrent quota enforcement conform to OpenAPI 3.1")
  public void paginationDualLookupAndConcurrentQuotaConformToOpenApi() {
    StudioStepAssertions.assertSelfServePaginationAndConcurrentQuota(
        validator(),
        requireRecorded(selfServeBatch, "self-serve probe batch"),
        requireRecorded(firstSelfServeAlias, "first self-serve alias"),
        requireRecorded(createdSecondStudioPublicId, "second studio public ID"),
        SECOND_STUDIO_DISPLAY_NAME,
        SECOND_STUDIO_ALIAS,
        BOB_STUDIO_ALIAS);
  }

  /** Reloads Alice's Chromium workspace and verifies 2 of 2 quota notice hides create button. */
  @Then(
      "reloading the workspace in headless Chromium displays the 2 of 2 studio quota reached notice"
          + " without a create button")
  public void reloadingWorkspaceShowsQuotaReachedWithoutCreateButton() {
    var session = requireRecorded(activeBrowserSession, "active self-serve browser session");
    var reloaded =
        ComposeStudioBrowserSupport.reloadWorkspaceAndCaptureStudios(
            session.driver(), BROWSER_TIMEOUT);
    assertThat(reloaded.hasInstanceAdminBadge()).isFalse();
    assertThat(reloaded.registrationStatusText())
        .isEqualTo("You have reached your studio limit (2 of 2 studios).");
    assertThat(reloaded.hasCreateStudioToggle()).isFalse();
    assertThat(reloaded.studios()).hasSize(2);
    StudioStepAssertions.assertWorkspaceStudioCardPresent(
        reloaded, SECOND_STUDIO_DISPLAY_NAME, SECOND_STUDIO_ALIAS, null);
    StudioStepAssertions.assertWorkspaceStudioCardPresent(
        reloaded,
        requireRecorded(firstSelfServeDisplayName, "first self-serve display name"),
        requireRecorded(firstSelfServeAlias, "first self-serve alias"),
        SELF_SERVE_STUDIO_DESCRIPTION);
  }

  private static ProfileApiHttpSupport.AuthenticatedHttpUser authenticateAndOnboardBob(
      ServingStackFixture fixture) {
    var bob =
        authenticateViaHttpOidc(
            fixture, "Bob Thorne", "bob.thorne@example.org", "google-sub-bob-self-serve");
    StudioApiHttpSupport.completeOnboardingViaHttp(fixture, bob, "Bob Thorne");
    return bob;
  }

  private StudioApiHttpSupport.SelfServeProbeBatch executeSelfServeBatch(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser alice,
      ProfileApiHttpSupport.AuthenticatedHttpUser bob,
      String existingAlias) {
    final var unauthList = StudioApiHttpSupport.listStudiosUnauthenticated(fixture);
    final var unauthCreate =
        StudioApiHttpSupport.createStudioUnauthenticated(fixture, "No Auth", "no-auth");
    final var missingCsrf =
        StudioApiHttpSupport.createStudioWithoutCsrf(fixture, alice, "No Csrf", "no-csrf");
    final var escalation =
        StudioApiHttpSupport.createStudio(
            fixture, alice, "Delegated Nope", "delegated-nope", null, bob.email());
    final var invalidAliases = StudioApiHttpSupport.sendInvalidAliasProbes(fixture, alice);
    final var invalidPayloads = StudioApiHttpSupport.sendInvalidPayloadProbes(fixture, alice);
    final var duplicateAlias =
        StudioApiHttpSupport.createStudio(fixture, alice, "Duplicate", existingAlias, null, null);
    var secondStudio = createSecondAliceAndBobStudios(fixture, alice, bob);
    var page1 = StudioApiHttpSupport.listStudios(fixture, alice, false, 2, null);
    var page2 =
        StudioApiHttpSupport.listStudios(
            fixture, alice, false, 2, ProfileStepAssertions.readNextPageToken(page1.body()));
    var internalV7 =
        ComposeStudioDatabaseInspector.findStudioInternalIdByAlias(fixture, SECOND_STUDIO_ALIAS);
    return new StudioApiHttpSupport.SelfServeProbeBatch(
        unauthList,
        unauthCreate,
        missingCsrf,
        escalation,
        invalidAliases,
        invalidPayloads,
        duplicateAlias,
        secondStudio.createResponse(),
        StudioApiHttpSupport.createStudio(
            fixture, alice, "Over Quota Guild", "over-quota-guild", null, null),
        page1,
        page2,
        StudioApiHttpSupport.listStudios(fixture, alice, true, null, null),
        StudioApiHttpSupport.fetchStudio(fixture, alice, secondStudio.publicId().toString()),
        StudioApiHttpSupport.fetchStudio(fixture, alice, SECOND_STUDIO_ALIAS),
        StudioApiHttpSupport.fetchStudio(fixture, alice, internalV7.toString()),
        StudioApiHttpSupport.fetchStudio(fixture, alice, "missing-troupe"),
        StudioApiHttpSupport.sendConcurrentCreateStudios(
            fixture, bob, "Race One", "race-one-guild", "Race Two", "race-two-guild"));
  }

  private CreatedSecondStudio createSecondAliceAndBobStudios(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser alice,
      ProfileApiHttpSupport.AuthenticatedHttpUser bob) {
    var secondCreate =
        StudioApiHttpSupport.createStudio(
            fixture, alice, SECOND_STUDIO_DISPLAY_NAME, SECOND_STUDIO_ALIAS, null, null);
    var secondStudio =
        StudioStepAssertions.assertValidCreatedStudio(
            validator(), secondCreate, SECOND_STUDIO_DISPLAY_NAME, SECOND_STUDIO_ALIAS, null, true);
    createdSecondStudioPublicId = secondStudio.publicId();
    var bobFirst =
        StudioApiHttpSupport.createStudio(
            fixture, bob, BOB_STUDIO_DISPLAY_NAME, BOB_STUDIO_ALIAS, null, null);
    StudioStepAssertions.assertValidCreatedStudio(
        validator(), bobFirst, BOB_STUDIO_DISPLAY_NAME, BOB_STUDIO_ALIAS, null, true);
    return new CreatedSecondStudio(secondCreate, secondStudio.publicId());
  }

  private void closeActiveBrowserSession() {
    var existing = activeBrowserSession;
    activeBrowserSession = null;
    if (existing != null) {
      existing.close();
    }
  }

  private OpenApiContractValidator validator() {
    if (contractValidator == null) {
      contractValidator = OpenApiContractValidator.fromDefaultClasspath();
    }
    return contractValidator;
  }

  private record CreatedSecondStudio(HttpProbeResponse createResponse, UUID publicId) {}
}

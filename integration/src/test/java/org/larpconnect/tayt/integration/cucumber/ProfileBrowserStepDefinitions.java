package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableMap;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

/**
 * Cucumber step definitions verifying end-to-end headless Chromium post-auth onboarding, returning
 * onboarded workspace entry, inline workspace Profile editing with optional field clearing, and
 * workspace sign-out.
 */
public final class ProfileBrowserStepDefinitions {

  private static final Duration BROWSER_TIMEOUT = Duration.ofSeconds(30);
  private static final String SESSION_PATH = "/api/auth/session";
  private static final String JSON_MEDIA_TYPE = "application/json";
  private static final String MULTILINE_BACKGROUND =
      "Parlor & Nordic larp enthusiast.\nHappy to NPC for local studios.";

  private ComposeAuthBrowserSupport.@Nullable ActiveAuthBrowserSession activeBrowserSession;
  private ComposeAuthBrowserSupport.@Nullable SignedInViewSnapshot lastWorkspaceSnapshot;
  private @Nullable String capturedRawSessionToken;
  private @Nullable OpenApiContractValidator contractValidator;

  /** Closes any active Selenium browser session and resets OIDC stub state after each scenario. */
  @After
  public void cleanUpProfileBrowserSession() {
    closeActiveBrowserSession();
    if (ServingStackFixture.isStarted()) {
      ServingStackFixture.acquire().resetOidcStub();
    }
  }

  /** Registers and onboards a Google user via Chromium, leaving the browser closed for re-login. */
  @Given(
      "authentication state is clean and {string} with email {string} and subject {string} has"
          + " completed onboarding with pronouns {string} and a multi-line background")
  public void userHasCompletedOnboardingAndClosedBrowser(
      String displayName, String email, String subject, String pronounChip) {
    startOnboardedBrowserSession(displayName, email, subject, pronounChip);
    closeActiveBrowserSession();
  }

  /** Registers and onboards a Google user via Chromium, keeping the workspace session open. */
  @Given(
      "authentication state is clean and {string} with email {string} and subject {string} has"
          + " completed onboarding with pronouns {string} and a multi-line background in an active"
          + " Chromium workspace")
  public void userHasCompletedOnboardingInActiveWorkspace(
      String displayName, String email, String subject, String pronounChip) {
    startOnboardedBrowserSession(displayName, email, subject, pronounChip);
  }

  /** Signs in, selects a quick-pick pronoun chip, enters a multi-line bio, and completes setup. */
  @When(
      "the visitor signs in with Google, picks pronoun chip {string}, enters a multi-line"
          + " background bio, and submits onboarding in headless Chromium")
  public void visitorSignsInPicksChipEntersBioAndSubmitsOnboarding(String pronounChip) {
    var browser = ComposeBrowserSupport.acquire(ServingStackFixture.acquire());
    closeActiveBrowserSession();
    activeBrowserSession =
        ComposeAuthBrowserSupport.openAndSignInExpectingOnboarding(browser, BROWSER_TIMEOUT);
    capturedRawSessionToken = requireSessionCookie(activeBrowserSession).value();
    lastWorkspaceSnapshot =
        ComposeProfileBrowserSupport.completeOnboarding(
            activeBrowserSession, null, pronounChip, null, MULTILINE_BACKGROUND, BROWSER_TIMEOUT);
  }

  /** Signs in again in a fresh Chromium session expecting direct workspace entry. */
  @When("the same onboarded user signs in again in a fresh headless Chromium session")
  public void sameOnboardedUserSignsInAgainInFreshBrowser() {
    var browser = ComposeBrowserSupport.acquire(ServingStackFixture.acquire());
    closeActiveBrowserSession();
    activeBrowserSession =
        ComposeAuthBrowserSupport.openAndSignInExpectingWorkspace(browser, BROWSER_TIMEOUT);
    capturedRawSessionToken = requireSessionCookie(activeBrowserSession).value();
    lastWorkspaceSnapshot =
        requireRecorded(activeBrowserSession.signedInView(), "signed-in workspace snapshot");
  }

  /** Opens inline workspace Edit profile, updates display name and custom pronouns, clears bio. */
  @When(
      "the user edits their profile inline to display name {string}, custom pronouns {string}, and"
          + " clears their background in headless Chromium")
  public void userEditsProfileInlineAndClearsBackground(
      String updatedDisplayName, String customPronouns) {
    lastWorkspaceSnapshot =
        ComposeProfileBrowserSupport.editWorkspaceProfile(
            requireRecorded(activeBrowserSession, "active workspace browser session"),
            updatedDisplayName,
            customPronouns,
            null,
            BROWSER_TIMEOUT);
  }

  /** Asserts Chromium transitioned into the workspace displaying name, email, pronouns, and bio. */
  @Then(
      "headless Chromium transitions to the signed-in workspace displaying {string}, {string},"
          + " pronouns {string}, and the multi-line background")
  public void chromiumTransitionsToWorkspaceWithPronounsAndBio(
      String expectedDisplayName, String expectedEmail, String expectedPronouns) {
    ProfileStepAssertions.assertWorkspaceProfileMatches(
        requireRecorded(lastWorkspaceSnapshot, "workspace view snapshot"),
        expectedDisplayName,
        expectedEmail,
        expectedPronouns,
        MULTILINE_BACKGROUND);
  }

  /** Asserts returning onboarded user bypassed onboarding and landed directly on the workspace. */
  @Then(
      "headless Chromium bypasses onboarding and lands directly on the signed-in workspace"
          + " displaying {string}, {string}, pronouns {string}, and the multi-line background")
  public void chromiumBypassesOnboardingDirectlyToWorkspace(
      String expectedDisplayName, String expectedEmail, String expectedPronouns) {
    ProfileStepAssertions.assertWorkspaceProfileMatches(
        requireRecorded(lastWorkspaceSnapshot, "workspace view snapshot"),
        expectedDisplayName,
        expectedEmail,
        expectedPronouns,
        MULTILINE_BACKGROUND);
  }

  /** Asserts GET /api/auth/session returns OpenAPI-valid JSON with onboardingCompleted true. */
  @Then("the authenticated session API reports OpenAPI-valid JSON with onboardingCompleted true")
  public void authenticatedSessionApiReportsOnboardingCompletedTrue() {
    var fixture = ServingStackFixture.acquire();
    var token = requireRecorded(capturedRawSessionToken, "raw session cookie token");
    var response =
        fixture.sendRequestWithHeaders(
            "GET",
            SESSION_PATH,
            ImmutableMap.of("Cookie", ComposeAuthBrowserSupport.SESSION_COOKIE_NAME + "=" + token));
    AuthStepAssertions.assertValidOpenApiJson(validator(), response, 200, JSON_MEDIA_TYPE);
    AuthStepAssertions.assertAuthenticatedSessionMatchesDatabase(fixture, response.body(), true);
  }

  /** Verifies V3 onboarding completion, pronouns, and multi-line background rows in PostgreSQL. */
  @Then(
      "PostgreSQL persists onboarding completion, pronouns {string}, and the multi-line background"
          + " for {string}")
  public void postgresPersistsOnboardingPronounsAndBackground(
      String expectedPronouns, String normalizedEmail) {
    var snapshot =
        ComposeProfileDatabaseInspector.inspectProfileByEmail(
            ServingStackFixture.acquire(), normalizedEmail.trim().toLowerCase(Locale.ROOT));
    ProfileStepAssertions.assertPersistedProfileMatches(
        snapshot, snapshot.displayName(), true, expectedPronouns, MULTILINE_BACKGROUND);
  }

  /** Clicks Sign out from the workspace view and verifies session revocation and signed-out UI. */
  @Then(
      "clicking Sign out from the signed-in workspace revokes the session and returns to the"
          + " signed-out welcome view")
  public void clickingSignOutFromWorkspaceRevokesSession() {
    var outcome =
        ComposeAuthBrowserSupport.clickSignOutAndVerify(
            requireRecorded(activeBrowserSession, "active workspace browser session"),
            BROWSER_TIMEOUT);
    AuthStepAssertions.assertSignedOutViewValid(outcome.signedOutView());
    assertThat(outcome.sessionCookieStillPresent())
        .as("tayt_session cookie cleared on workspace sign-out")
        .isFalse();
    var fixture = ServingStackFixture.acquire();
    var token = requireRecorded(capturedRawSessionToken, "raw session cookie token");
    assertThat(ComposeAuthDatabaseInspector.countSessionsMatchingRawToken(fixture, token))
        .as("revoked workspace session deleted from PostgreSQL")
        .isZero();
    var replay =
        fixture.sendRequestWithHeaders(
            "GET",
            SESSION_PATH,
            ImmutableMap.of("Cookie", ComposeAuthBrowserSupport.SESSION_COOKIE_NAME + "=" + token));
    AuthStepAssertions.assertValidOpenApiJson(validator(), replay, 200, JSON_MEDIA_TYPE);
    AuthStepAssertions.assertUnauthenticatedSessionBody(replay.body(), true);
  }

  /** Asserts updated workspace DOM reflects new display name, custom pronouns, and omitted bio. */
  @Then(
      "headless Chromium displays updated workspace profile {string}, {string}, pronouns {string},"
          + " and omits the cleared background")
  public void chromiumDisplaysUpdatedWorkspaceWithoutClearedBackground(
      String expectedDisplayName, String expectedEmail, String expectedPronouns) {
    ProfileStepAssertions.assertWorkspaceProfileMatches(
        requireRecorded(lastWorkspaceSnapshot, "updated workspace snapshot"),
        expectedDisplayName,
        expectedEmail,
        expectedPronouns,
        null);
  }

  /** Verifies PostgreSQL updated display name and pronouns while deleting the background row. */
  @Then(
      "PostgreSQL retains display name {string}, pronouns {string}, and deletes the background"
          + " projection row for {string}")
  public void postgresRetainsUpdatedFieldsAndDeletesClearedBackgroundRow(
      String expectedDisplayName, String expectedPronouns, String normalizedEmail) {
    var snapshot =
        ComposeProfileDatabaseInspector.inspectProfileByEmail(
            ServingStackFixture.acquire(), normalizedEmail.trim().toLowerCase(Locale.ROOT));
    ProfileStepAssertions.assertPersistedProfileMatches(
        snapshot, expectedDisplayName, true, expectedPronouns, null);
  }

  private void startOnboardedBrowserSession(
      String displayName, String email, String subject, String pronounChip) {
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(subject, email, displayName, true, false));
    var browser = ComposeBrowserSupport.acquire(fixture);
    closeActiveBrowserSession();
    activeBrowserSession =
        ComposeAuthBrowserSupport.openAndSignInExpectingOnboarding(browser, BROWSER_TIMEOUT);
    capturedRawSessionToken = requireSessionCookie(activeBrowserSession).value();
    lastWorkspaceSnapshot =
        ComposeProfileBrowserSupport.completeOnboarding(
            activeBrowserSession, null, pronounChip, null, MULTILINE_BACKGROUND, BROWSER_TIMEOUT);
  }

  private void closeActiveBrowserSession() {
    var existing = activeBrowserSession;
    activeBrowserSession = null;
    if (existing != null) {
      existing.close();
    }
  }

  private static ComposeAuthBrowserSupport.SessionCookieSnapshot requireSessionCookie(
      ComposeAuthBrowserSupport.ActiveAuthBrowserSession session) {
    return requireRecorded(session.sessionCookie(), "tayt_session browser cookie");
  }

  private static <T> T requireRecorded(@Nullable T value, String description) {
    if (value == null) {
      throw new AssertionError("Missing " + description);
    }
    return value;
  }

  private OpenApiContractValidator validator() {
    if (contractValidator == null) {
      contractValidator = OpenApiContractValidator.fromDefaultClasspath();
    }
    return contractValidator;
  }
}

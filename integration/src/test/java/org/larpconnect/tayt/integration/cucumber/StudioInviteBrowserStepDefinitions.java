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
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

/**
 * Cucumber step definitions exercising headless Chromium end-to-end Studio magic-link invite
 * journeys: Instance Admin panel minting, plain-HTTP copy check, signed-out {@code #invite=}
 * scrubbing, OIDC and onboarding banner continuity, {@code EMAIL_MISMATCH} account switching versus
 * ordinary sign-out, dismiss, malformed fragment scrubbing, and duplicate-alias UI recovery.
 */
public final class StudioInviteBrowserStepDefinitions {

  private static final Duration BROWSER_TIMEOUT = Duration.ofSeconds(30);

  private boolean scenarioTouchedInviteState;
  private @Nullable OpenApiContractValidator contractValidator;
  private ComposeAuthBrowserSupport.@Nullable ActiveAuthBrowserSession activeAuthSession;
  private ComposeStudioInviteBrowserSupport.@Nullable ActiveInviteBrowserSession
      activeInviteSession;
  private @Nullable String adminDisplayName;
  private @Nullable String adminEmail;
  private @Nullable String adminSubject;
  private @Nullable String inviteeDisplayName;
  private @Nullable String inviteeEmail;
  private @Nullable String inviteeSubject;
  private ComposeAuthBrowserSupport.@Nullable OnboardingViewSnapshot adminOnboardingView;
  private ComposeAuthBrowserSupport.@Nullable SignedInViewSnapshot adminOnboardedView;
  private ComposeAdminInvitePanelBrowserSupport.@Nullable MintedInviteBrowserOutcome mintedInUi;
  private @Nullable String secondMintedRawToken;
  private StudioInviteBrowserFlows.@Nullable VisitorRedemptionJourney visitorJourney;
  private StudioInviteBrowserFlows.@Nullable BrowserEdgeJourney edgeJourney;

  /**
   * Closes any open Chromium browser sessions, resets OIDC stub and auth/studio/invite tables, and
   * restores default server YAML configuration.
   */
  @After(order = 100)
  public void cleanUpStudioInviteBrowserScenario() {
    try {
      closeBrowserSessions();
    } finally {
      cleanUpInviteFixtureStateIfTouched();
    }
  }

  /** Resets browser scenario state and configures server YAML in INVITE_ONLY mode. */
  @Given("studio invite browser state is clean in INVITE_ONLY mode with bootstrap admin {string}")
  public void cleanBrowserStateInInviteOnlyMode(String bootstrapAdminEmail) {
    scenarioTouchedInviteState = true;
    closeBrowserSessions();
    mintedInUi = null;
    secondMintedRawToken = null;
    edgeJourney = null;
    adminEmail = bootstrapAdminEmail;
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    ComposeStudioConfigSupport.ensureConfig(
        fixture, ComposeStudioConfigSupport.inviteOnlyConfig(bootstrapAdminEmail));
  }

  /** Signs in as Instance Admin in Chromium, mints an invite in the UI panel, and clicks copy. */
  @When(
      "Instance Admin {string} \\({string}, {string}\\) mints an invite in the Chromium Studio"
          + " invites panel and clicks copy")
  public void instanceAdminMintsInviteInChromiumPanel(
      String displayName, String email, String subject) {
    scenarioTouchedInviteState = true;
    adminDisplayName = displayName;
    adminEmail = email;
    adminSubject = subject;
    var fixture = ServingStackFixture.acquire();
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(subject, email, displayName, true, false));
    var browser = ComposeBrowserSupport.acquire(fixture);
    closeBrowserSessions();
    activeAuthSession =
        ComposeAuthBrowserSupport.openAndSignInExpectingOnboarding(browser, BROWSER_TIMEOUT);
    adminOnboardingView = activeAuthSession.onboardingView();
    adminOnboardedView =
        ComposeProfileBrowserSupport.completeOnboarding(
            activeAuthSession, null, "they/them", null, null, BROWSER_TIMEOUT);
    mintedInUi =
        ComposeAdminInvitePanelBrowserSupport.mintInviteInUi(
            activeAuthSession.driver(), null, "Launch Guild Invite", BROWSER_TIMEOUT);
    closeBrowserSessions();
  }

  /** Opens the minted magic link while signed out, signs in, onboards, and creates a Studio. */
  @When(
      "a signed-out visitor opens the minted magic link in headless Chromium, signs in as {string}"
          + " \\({string}, {string}\\), completes onboarding, and creates studio {string}")
  public void signedOutVisitorRedeemsMintedLinkInChromium(
      String displayName, String email, String subject, String studioDisplayName) {
    scenarioTouchedInviteState = true;
    inviteeDisplayName = displayName;
    inviteeEmail = email;
    inviteeSubject = subject;
    var minted = requireRecorded(mintedInUi, "minted invite UI outcome");
    var fixture = ServingStackFixture.acquire();
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(subject, email, displayName, true, false));
    var browser = ComposeBrowserSupport.acquire(fixture);
    closeBrowserSessions();
    activeInviteSession =
        ComposeStudioInviteBrowserSupport.openMagicLinkWhileSignedOut(
            browser, minted.magicLinkUrl(), BROWSER_TIMEOUT);
    var arrival = activeInviteSession.arrivalSnapshot();
    var onboarding =
        ComposeStudioInviteBrowserSupport.signInFromSignedOutExpectingOnboarding(
            activeInviteSession.driver(), BROWSER_TIMEOUT);
    var workspace =
        ComposeStudioInviteBrowserSupport.completeOnboardingAndAwaitInvite(
            activeInviteSession.driver(), "she/her", BROWSER_TIMEOUT);
    var redemption =
        ComposeStudioInviteBrowserSupport.redeemInviteViaCreateStudioForm(
            activeInviteSession.driver(),
            studioDisplayName,
            null,
            "Invited studio",
            BROWSER_TIMEOUT);
    visitorJourney =
        new StudioInviteBrowserFlows.VisitorRedemptionJourney(
            arrival, onboarding, workspace, redemption);
    closeBrowserSessions();
  }

  /** Exercises INVITE_ONLY view, malformed hash, dismiss/logout, EMAIL_MISMATCH, and 409 retry. */
  @When(
      "Chromium exercises INVITE_ONLY regular-user view, malformed fragment scrubbing, dismiss and"
          + " ordinary sign-out clearing, EMAIL_MISMATCH account switching, and duplicate-alias UI"
          + " recovery")
  public void chromiumExercisesEdgeInviteFlowsAndDuplicateAliasRecovery() {
    scenarioTouchedInviteState = true;
    edgeJourney =
        StudioInviteBrowserFlows.runEdgeInviteFlows(
            ServingStackFixture.acquire(),
            validator(),
            requireRecorded(adminEmail, "bootstrap admin email"),
            BROWSER_TIMEOUT);
  }

  /** Verifies URL scrubbing, OIDC/onboarding continuity, hidden ownerEmail, and cleared storage. */
  @Then(
      "headless Chromium scrubbed the fragment immediately, carried the pending invite across OIDC"
          + " and onboarding, hid ownerEmail during creation, and cleared sessionStorage on 201")
  public void assertVisitorMagicLinkRedemptionJourney() {
    var minted = requireRecorded(mintedInUi, "minted invite UI outcome");
    var journey = requireRecorded(visitorJourney, "visitor redemption journey");
    assertMintedUiOutcomeAndActiveRow(minted);
    assertVisitorJourneyBannersAndStorage(minted.extractedRawToken(), journey);
    assertThat(journey.redemption().hadOwnerEmailInput()).isFalse();
    assertThat(journey.redemption().derivedAlias()).isEqualTo("starlight-guild");
    assertThat(journey.redemption().pendingTokenInSessionStorage()).isNull();
    assertThat(journey.redemption().hasInviteBanner()).isFalse();
    StudioStepAssertions.assertWorkspaceStudioCardPresent(
        journey.redemption().updatedWorkspace(),
        "Starlight Guild",
        "starlight-guild",
        "Invited studio");
  }

  /** Verifies Admin UI panel shows REDEEMED + studio alias and revokes a second active invite. */
  @Then(
      "the Instance Admin Chromium Studio invites panel displays REDEEMED with alias {string} and"
          + " revokes a second active invite")
  public void assertAdminPanelShowsRedeemedAndRevokesSecondInvite(String expectedAlias) {
    var fixture = ServingStackFixture.acquire();
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            requireRecorded(adminSubject, "admin subject"),
            requireRecorded(adminEmail, "admin email"),
            requireRecorded(adminDisplayName, "admin display name"),
            true,
            false));
    var browser = ComposeBrowserSupport.acquire(fixture);
    closeBrowserSessions();
    activeAuthSession =
        ComposeAuthBrowserSupport.openAndSignInExpectingWorkspace(browser, BROWSER_TIMEOUT);
    assertThat(
            requireRecorded(activeAuthSession.signedInView(), "admin signed-in view")
                .severeConsoleErrors())
        .as("admin workspace sign-in console errors")
        .isEmpty();
    var panel =
        ComposeAdminInvitePanelBrowserSupport.awaitAndCapturePanel(
            activeAuthSession.driver(), BROWSER_TIMEOUT);
    assertThat(panel.severeConsoleErrors()).isEmpty();
    assertThat(panel.invites())
        .anySatisfy(row -> {
          assertThat(row.state()).isEqualTo("REDEEMED");
          assertThat(row.redeemedStudioAlias()).isEqualTo(expectedAlias);
          assertThat(row.hasRevokeButton()).isFalse();
        });
    mintAndRevokeSecondInviteInUi(activeAuthSession);
    closeBrowserSessions();
  }

  /** Asserts replaying the redeemed browser invite returns 409 and logs contain zero raw tokens. */
  @Then(
      "replaying the redeemed browser invite returns 409 and server ECS logs, server stderr, and"
          + " HAProxy logs contain zero raw invite tokens")
  public void assertBrowserReplayReturns409AndZeroLogLeakage() {
    var fixture = ServingStackFixture.acquire();
    var minted = requireRecorded(mintedInUi, "minted invite UI outcome");
    var invitee =
        authenticateViaHttpOidc(
            fixture,
            requireRecorded(inviteeDisplayName, "invitee display name"),
            requireRecorded(inviteeEmail, "invitee email"),
            requireRecorded(inviteeSubject, "invitee subject"));
    var replay =
        StudioApiHttpSupport.createStudio(
            fixture,
            invitee,
            "Replay Browser Guild",
            "replay-browser-guild",
            null,
            null,
            minted.extractedRawToken());
    StudioStepAssertions.assertStudioProblemResponse(validator(), replay, 409);
    var rawTokens = collectMintedRawTokens();
    assertThat(rawTokens).as("recorded browser raw invite tokens").isNotEmpty();
    StudioInviteStepAssertions.assertNoTokenLeakageInLogs(fixture, rawTokens);
  }

  /** Asserts regular INVITE_ONLY guidance, absent admin panel, and malformed fragment scrubbing. */
  @Then(
      "regular users in INVITE_ONLY see invitation guidance without the admin invite panel and"
          + " malformed fragments scrub to INVALID_TOKEN without storing a token")
  public void assertInviteOnlyGuidanceAndMalformedFragmentScrub() {
    var journey = requireRecorded(edgeJourney, "browser edge journey");
    var uninvited = journey.uninvitedRegularView();
    assertThat(uninvited.hasAdminInvitesPanel()).isFalse();
    assertThat(uninvited.workspace().hasCreateStudioToggle()).isFalse();
    assertThat(uninvited.workspace().registrationStatusText().toLowerCase(Locale.ROOT))
        .contains("invit");
    assertThat(uninvited.workspace().severeConsoleErrors()).isEmpty();
    var malformed = journey.malformedArrival();
    assertThat(malformed.currentUrl()).doesNotContain("#");
    assertThat(malformed.pendingTokenInSessionStorage()).isNull();
    assertThat(malformed.bannerStatus()).isEqualTo("INVALID_TOKEN");
    assertThat(malformed.bannerMessage()).isNotBlank();
    assertThat(malformed.severeConsoleErrors()).isEmpty();
  }

  /**
   * Asserts zero-PII EMAIL_MISMATCH switch-account preserves storage while logout/dismiss clear.
   */
  @Then(
      "EMAIL_MISMATCH shows a zero-PII banner where switching accounts preserves sessionStorage"
          + " while ordinary sign-out and dismiss clear it")
  public void assertEmailMismatchSwitchAccountVersusOrdinarySignOutAndDismiss() {
    var journey = requireRecorded(edgeJourney, "browser edge journey");
    assertThat(journey.intermediateSevereConsoleErrors()).isEmpty();
    assertThat(journey.dismissOutcome().pendingTokenInSessionStorage()).isNull();
    assertThat(journey.dismissOutcome().hasInviteBanner()).isFalse();
    assertThat(journey.dismissOutcome().severeConsoleErrors()).isEmpty();
    assertThat(journey.ordinaryLogoutOutcome().sessionCookieStillPresent()).isFalse();
    assertThat(journey.ordinaryLogoutOutcome().signedOutInvite().pendingTokenInSessionStorage())
        .isNull();
    assertThat(journey.ordinaryLogoutOutcome().signedOutInvite().hasInviteBanner()).isFalse();
    assertThat(journey.ordinaryLogoutOutcome().signedOutInvite().severeConsoleErrors()).isEmpty();
    assertMismatchBannerAndSwitchOutcome(journey);
  }

  /** Asserts matching restricted-email user recovers from duplicate-alias 409 and zero log leak. */
  @Then(
      "the matching restricted-email user recovers from a duplicate-alias 409 error in Chromium"
          + " without losing the pending invite token, redeems cleanly, and leaves zero raw invite"
          + " tokens in server or proxy logs")
  public void assertMatchedUserRecoversFromDuplicateAlias409() {
    var journey = requireRecorded(edgeJourney, "browser edge journey");
    var matchedWorkspace = journey.matchedWorkspace();
    assertThat(matchedWorkspace.bannerStatus()).isEqualTo("USABLE");
    assertThat(matchedWorkspace.bannerExpireTime()).isNotBlank();
    assertThat(matchedWorkspace.hasSwitchAccountButton()).isFalse();
    assertThat(matchedWorkspace.severeConsoleErrors()).isEmpty();
    assertThat(matchedWorkspace.studiosWorkspace().severeConsoleErrors()).isEmpty();
    assertThat(matchedWorkspace.studiosWorkspace().hasCreateStudioToggle()).isTrue();
    var recovery = journey.duplicateRecovery();
    assertThat(recovery.duplicateErrorMessage()).isNotBlank();
    assertThat(recovery.formStayedOpenAfterError()).isTrue();
    assertThat(recovery.tokenAfterDuplicateError()).isEqualTo(journey.restrictedRawToken());
    assertThat(recovery.unexpectedErrorsDuringConflict()).isEmpty();
    assertThat(recovery.retryOutcome().hadOwnerEmailInput()).isFalse();
    assertThat(recovery.retryOutcome().pendingTokenInSessionStorage()).isNull();
    assertThat(recovery.retryOutcome().hasInviteBanner()).isFalse();
    StudioStepAssertions.assertWorkspaceStudioCardPresent(
        recovery.retryOutcome().updatedWorkspace(), "Recovered Guild", "recovered-guild", null);
    assertThat(journey.mintedRawTokens())
        .as("recorded edge-journey raw invite tokens")
        .isNotEmpty();
    StudioInviteStepAssertions.assertNoTokenLeakageInLogs(
        ServingStackFixture.acquire(), journey.mintedRawTokens());
  }

  private void assertMintedUiOutcomeAndActiveRow(
      ComposeAdminInvitePanelBrowserSupport.MintedInviteBrowserOutcome minted) {
    assertThat(requireRecorded(adminOnboardingView, "admin onboarding view").severeConsoleErrors())
        .as("admin sign-in and onboarding console errors")
        .isEmpty();
    assertThat(requireRecorded(adminOnboardedView, "admin onboarded view").severeConsoleErrors())
        .isEmpty();
    assertThat(minted.magicLinkUrl())
        .startsWith(ComposeBrowserSupport.HAPROXY_INTERNAL_URL + "#invite=");
    assertThat(
            StudioInviteStepAssertions.INVITE_TOKEN_PATTERN
                .matcher(minted.extractedRawToken())
                .matches())
        .isTrue();
    assertThat(minted.copyFeedbackText()).isNotBlank();
    assertThat(minted.updatedPanel().severeConsoleErrors()).isEmpty();
    assertThat(minted.updatedPanel().invites())
        .anySatisfy(row -> {
          assertThat(row.label()).isEqualTo("Launch Guild Invite");
          assertThat(row.state()).isEqualTo("ACTIVE");
          assertThat(row.hasRevokeButton()).isTrue();
        });
  }

  private void mintAndRevokeSecondInviteInUi(
      ComposeAuthBrowserSupport.ActiveAuthBrowserSession session) {
    var second =
        ComposeAdminInvitePanelBrowserSupport.mintInviteInUi(
            session.driver(), null, "Revoke In UI", BROWSER_TIMEOUT);
    secondMintedRawToken = second.extractedRawToken();
    assertThat(second.updatedPanel().severeConsoleErrors()).isEmpty();
    var activeRow =
        second.updatedPanel().invites().stream()
            .filter(row -> "Revoke In UI".equals(row.label()))
            .findFirst()
            .orElseThrow();
    assertThat(activeRow.state()).isEqualTo("ACTIVE");
    assertThat(activeRow.hasRevokeButton()).isTrue();
    var afterRevoke =
        ComposeAdminInvitePanelBrowserSupport.revokeInviteInUi(
            session.driver(), activeRow.inviteId(), BROWSER_TIMEOUT);
    assertThat(afterRevoke.severeConsoleErrors()).isEmpty();
    assertThat(afterRevoke.invites())
        .anySatisfy(row -> {
          assertThat(row.inviteId()).isEqualTo(activeRow.inviteId());
          assertThat(row.state()).isEqualTo("REVOKED");
          assertThat(row.hasRevokeButton()).isFalse();
        });
  }

  private static void assertVisitorJourneyBannersAndStorage(
      String rawToken, StudioInviteBrowserFlows.VisitorRedemptionJourney journey) {
    assertThat(journey.arrival().currentUrl()).doesNotContain("#");
    assertThat(journey.arrival().pendingTokenInSessionStorage()).isEqualTo(rawToken);
    assertThat(journey.arrival().bannerStatus()).isEqualTo("pending-auth");
    assertNonPiiBannerMessage(
        journey.arrival().bannerMessage(),
        "arrival banner message",
        rawToken,
        "Launch Guild Invite");
    assertThat(journey.arrival().severeConsoleErrors()).isEmpty();
    assertThat(journey.onboarding().currentUrl()).doesNotContain("#");
    assertThat(journey.onboarding().bannerStatus()).isEqualTo("pending-onboarding");
    assertThat(journey.onboarding().pendingTokenInSessionStorage()).isEqualTo(rawToken);
    assertNonPiiBannerMessage(
        journey.onboarding().bannerMessage(),
        "onboarding banner message",
        rawToken,
        "Launch Guild Invite");
    assertThat(journey.onboarding().severeConsoleErrors()).isEmpty();
    assertThat(journey.workspace().currentUrl()).doesNotContain("#");
    assertThat(journey.workspace().bannerStatus()).isEqualTo("USABLE");
    assertThat(journey.workspace().bannerExpireTime()).isNotBlank();
    assertNonPiiBannerMessage(
        journey.workspace().bannerMessage(),
        "workspace banner message",
        rawToken,
        "Launch Guild Invite");
    assertThat(journey.workspace().severeConsoleErrors()).isEmpty();
    assertThat(journey.workspace().studiosWorkspace().severeConsoleErrors()).isEmpty();
    assertThat(journey.workspace().studiosWorkspace().hasCreateStudioToggle()).isTrue();
  }

  private static void assertMismatchBannerAndSwitchOutcome(
      StudioInviteBrowserFlows.BrowserEdgeJourney journey) {
    var mismatch = journey.mismatchWorkspace();
    assertThat(mismatch.bannerStatus()).isEqualTo("EMAIL_MISMATCH");
    assertThat(mismatch.bannerExpireTime()).isNull();
    assertThat(mismatch.hasSwitchAccountButton()).isTrue();
    assertThat(mismatch.hasDismissButton()).isTrue();
    assertThat(mismatch.severeConsoleErrors()).isEmpty();
    assertThat(mismatch.studiosWorkspace().severeConsoleErrors()).isEmpty();
    assertThat(mismatch.studiosWorkspace().hasCreateStudioToggle()).isFalse();
    assertNonPiiBannerMessage(
        mismatch.bannerMessage(),
        "mismatch banner message",
        journey.restrictedRawToken(),
        "Restricted Target");
    assertThat(
            requireRecorded(mismatch.bannerMessage(), "mismatch banner message")
                .toLowerCase(Locale.ROOT))
        .doesNotContain("target.user@example.org");
    assertThat(journey.switchAccountOutcome().sessionCookieStillPresent()).isFalse();
    assertThat(journey.switchAccountOutcome().signedOutInvite().pendingTokenInSessionStorage())
        .isEqualTo(journey.restrictedRawToken());
    assertThat(journey.switchAccountOutcome().signedOutInvite().bannerStatus())
        .isEqualTo("pending-auth");
    assertThat(journey.switchAccountOutcome().signedOutInvite().severeConsoleErrors()).isEmpty();
  }

  private static void assertNonPiiBannerMessage(
      @Nullable String bannerMessage, String description, String rawToken, String adminOnlyLabel) {
    var message = requireRecorded(bannerMessage, description);
    assertThat(message).as(description).isNotBlank().doesNotContain(rawToken);
    assertThat(message.toLowerCase(Locale.ROOT))
        .as(description)
        .doesNotContain(adminOnlyLabel.toLowerCase(Locale.ROOT));
  }

  private void cleanUpInviteFixtureStateIfTouched() {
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

  private void closeBrowserSessions() {
    var auth = activeAuthSession;
    activeAuthSession = null;
    var invite = activeInviteSession;
    activeInviteSession = null;
    try {
      if (auth != null) {
        auth.close();
      }
    } finally {
      if (invite != null) {
        invite.close();
      }
    }
  }

  private ImmutableList<String> collectMintedRawTokens() {
    var tokens = ImmutableList.<String>builder();
    if (mintedInUi != null) {
      tokens.add(mintedInUi.extractedRawToken());
    }
    if (secondMintedRawToken != null) {
      tokens.add(secondMintedRawToken);
    }
    if (edgeJourney != null) {
      tokens.addAll(edgeJourney.mintedRawTokens());
    }
    return tokens.build();
  }

  private OpenApiContractValidator validator() {
    if (contractValidator == null) {
      contractValidator = OpenApiContractValidator.fromDefaultClasspath();
    }
    return contractValidator;
  }
}

package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.DismissInviteOutcome;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.DuplicateAliasRecoveryOutcome;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.InviteRedemptionBrowserOutcome;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.OnboardingInviteSnapshot;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.OrdinaryLogoutOutcome;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.SignedOutInviteSnapshot;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.SwitchAccountOutcome;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.WorkspaceInviteSnapshot;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

final class StudioInviteBrowserFlows {

  private StudioInviteBrowserFlows() {}

  static BrowserEdgeJourney runEdgeInviteFlows(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      String bootstrapEmail,
      Duration timeout) {
    var setup = seedEdgeActorsAndInvites(fixture, validator, bootstrapEmail);
    var browser = ComposeBrowserSupport.acquire(fixture);
    var intermediateErrors = ImmutableList.<String>builder();
    var uninvitedView =
        captureUninvitedRegularView(
            fixture, browser, setup.wrongUser(), timeout, intermediateErrors);
    var malformedArrival = openMalformedMagicLink(browser, timeout);
    var dismissOutcome =
        runDismissInviteFlow(browser, setup.dismissRawToken(), timeout, intermediateErrors);
    var ordinaryLogoutOutcome =
        runOrdinaryLogoutClearFlow(
            fixture,
            browser,
            setup.wrongUser(),
            setup.logoutRawToken(),
            timeout,
            intermediateErrors);
    var mismatchAndRecovery =
        runMismatchSwitchAndDuplicateAliasRecovery(
            fixture,
            browser,
            setup.wrongUser(),
            setup.targetUser(),
            setup.restrictedRawToken(),
            timeout,
            intermediateErrors);
    return new BrowserEdgeJourney(
        uninvitedView,
        malformedArrival,
        dismissOutcome,
        ordinaryLogoutOutcome,
        mismatchAndRecovery.mismatchWorkspace(),
        mismatchAndRecovery.switchOutcome(),
        mismatchAndRecovery.matchedWorkspace(),
        mismatchAndRecovery.duplicateRecovery(),
        setup.restrictedRawToken(),
        ImmutableList.of(
            setup.restrictedRawToken(), setup.dismissRawToken(), setup.logoutRawToken()),
        intermediateErrors.build());
  }

  private static EdgeFlowSetup seedEdgeActorsAndInvites(
      ServingStackFixture fixture, OpenApiContractValidator validator, String bootstrapEmail) {
    var admin =
        StudioInviteApiProbeBatches.authenticateAndOnboard(
            fixture, "Ops Director", bootstrapEmail, "sub-edge-ops");
    StudioStepAssertions.assertValidCreatedStudio(
        validator,
        StudioApiHttpSupport.createStudio(
            fixture, admin, "Occupied Guild", "occupied-guild", null, null),
        "Occupied Guild",
        "occupied-guild",
        null,
        true);
    var wrongUser =
        StudioInviteApiProbeBatches.authenticateAndOnboard(
            fixture, "Wrong User", "wrong.user@example.org", "sub-edge-wrong");
    var targetUser =
        StudioInviteApiProbeBatches.authenticateAndOnboard(
            fixture, "Target User", "target.user@example.org", "sub-edge-target");
    var restrictedInvite =
        StudioInviteApiProbeBatches.mintInvite(
            fixture, validator, admin, targetUser.email(), "Restricted Target");
    var dismissInvite =
        StudioInviteApiProbeBatches.mintInvite(
            fixture, validator, admin, null, "Dismissable Invite");
    var logoutInvite =
        StudioInviteApiProbeBatches.mintInvite(
            fixture, validator, admin, null, "Logout Clear Invite");
    return new EdgeFlowSetup(
        wrongUser,
        targetUser,
        restrictedInvite.rawToken(),
        dismissInvite.rawToken(),
        logoutInvite.rawToken());
  }

  private static UninvitedRegularView captureUninvitedRegularView(
      ServingStackFixture fixture,
      ComposeBrowserSupport browser,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      Duration timeout,
      ImmutableList.Builder<String> intermediateErrors) {
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            "sub-edge-wrong", user.email(), "Wrong User", true, false));
    try (var session =
        ComposeAuthBrowserSupport.openAndSignInExpectingWorkspace(browser, timeout)) {
      intermediateErrors.addAll(
          StudioStepAssertions.requireRecorded(session.signedInView(), "uninvited signed-in view")
              .severeConsoleErrors());
      var workspace =
          ComposeStudioBrowserSupport.awaitAndCaptureWorkspaceStudios(session.driver(), timeout);
      var hasAdminPanel =
          ComposeAdminInvitePanelBrowserSupport.hasAdminInvitesPanel(session.driver());
      return new UninvitedRegularView(hasAdminPanel, workspace);
    }
  }

  private static SignedOutInviteSnapshot openMalformedMagicLink(
      ComposeBrowserSupport browser, Duration timeout) {
    var malformedUrl = ComposeBrowserSupport.HAPROXY_INTERNAL_URL + "#invite=bad!token";
    try (var session =
        ComposeStudioInviteBrowserSupport.openMagicLinkWhileSignedOut(
            browser, malformedUrl, timeout)) {
      return session.arrivalSnapshot();
    }
  }

  private static DismissInviteOutcome runDismissInviteFlow(
      ComposeBrowserSupport browser,
      String rawToken,
      Duration timeout,
      ImmutableList.Builder<String> intermediateErrors) {
    var url = ComposeBrowserSupport.HAPROXY_INTERNAL_URL + "#invite=" + rawToken;
    try (var session =
        ComposeStudioInviteBrowserSupport.openMagicLinkWhileSignedOut(browser, url, timeout)) {
      intermediateErrors.addAll(session.arrivalSnapshot().severeConsoleErrors());
      return ComposeStudioInviteBrowserSupport.clickDismissInviteBanner(session.driver(), timeout);
    }
  }

  private static OrdinaryLogoutOutcome runOrdinaryLogoutClearFlow(
      ServingStackFixture fixture,
      ComposeBrowserSupport browser,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String rawToken,
      Duration timeout,
      ImmutableList.Builder<String> intermediateErrors) {
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            "sub-edge-wrong", user.email(), "Wrong User", true, false));
    var url = ComposeBrowserSupport.HAPROXY_INTERNAL_URL + "#invite=" + rawToken;
    try (var session =
        ComposeStudioInviteBrowserSupport.openMagicLinkWhileSignedOut(browser, url, timeout)) {
      intermediateErrors.addAll(session.arrivalSnapshot().severeConsoleErrors());
      var workspace =
          ComposeStudioInviteBrowserSupport.signInFromSignedOutExpectingWorkspace(
              session.driver(), timeout);
      intermediateErrors.addAll(workspace.severeConsoleErrors());
      return ComposeStudioInviteBrowserSupport.clickOrdinarySignOutAndAwaitSignedOut(
          session.driver(), timeout);
    }
  }

  private static MismatchAndRecoveryOutcome runMismatchSwitchAndDuplicateAliasRecovery(
      ServingStackFixture fixture,
      ComposeBrowserSupport browser,
      ProfileApiHttpSupport.AuthenticatedHttpUser wrongUser,
      ProfileApiHttpSupport.AuthenticatedHttpUser targetUser,
      String restrictedToken,
      Duration timeout,
      ImmutableList.Builder<String> intermediateErrors) {
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            "sub-edge-wrong", wrongUser.email(), "Wrong User", true, false));
    var url = ComposeBrowserSupport.HAPROXY_INTERNAL_URL + "#invite=" + restrictedToken;
    try (var session =
        ComposeStudioInviteBrowserSupport.openMagicLinkWhileSignedOut(browser, url, timeout)) {
      intermediateErrors.addAll(session.arrivalSnapshot().severeConsoleErrors());
      var mismatchWorkspace =
          ComposeStudioInviteBrowserSupport.signInFromSignedOutExpectingWorkspace(
              session.driver(), timeout);
      var switchOutcome =
          ComposeStudioInviteBrowserSupport.clickSwitchAccountAndAwaitSignedOut(
              session.driver(), timeout);
      fixture.selectOidcPersona(
          new ComposeOidcStubSupport.OidcPersona(
              "sub-edge-target", targetUser.email(), "Target User", true, false));
      var matchedWorkspace =
          ComposeStudioInviteBrowserSupport.signInFromSignedOutExpectingWorkspace(
              session.driver(), timeout);
      var duplicateRecovery =
          ComposeStudioInviteBrowserSupport.submitDuplicateAliasAndVerifyInvitePreserved(
              session.driver(), "Recovered Guild", "occupied-guild", "recovered-guild", timeout);
      return new MismatchAndRecoveryOutcome(
          mismatchWorkspace, switchOutcome, matchedWorkspace, duplicateRecovery);
    }
  }

  @Immutable
  record VisitorRedemptionJourney(
      SignedOutInviteSnapshot arrival,
      OnboardingInviteSnapshot onboarding,
      WorkspaceInviteSnapshot workspace,
      InviteRedemptionBrowserOutcome redemption) {}

  @Immutable
  record UninvitedRegularView(
      boolean hasAdminInvitesPanel,
      ComposeStudioBrowserSupport.WorkspaceStudiosSnapshot workspace) {}

  @Immutable
  private record EdgeFlowSetup(
      ProfileApiHttpSupport.AuthenticatedHttpUser wrongUser,
      ProfileApiHttpSupport.AuthenticatedHttpUser targetUser,
      String restrictedRawToken,
      String dismissRawToken,
      String logoutRawToken) {

    @Override
    public String toString() {
      return "EdgeFlowSetup[restrictedRawToken=[REDACTED], dismissRawToken=[REDACTED],"
          + " logoutRawToken=[REDACTED]]";
    }
  }

  @Immutable
  private record MismatchAndRecoveryOutcome(
      WorkspaceInviteSnapshot mismatchWorkspace,
      SwitchAccountOutcome switchOutcome,
      WorkspaceInviteSnapshot matchedWorkspace,
      DuplicateAliasRecoveryOutcome duplicateRecovery) {}

  @Immutable
  record BrowserEdgeJourney(
      UninvitedRegularView uninvitedRegularView,
      SignedOutInviteSnapshot malformedArrival,
      DismissInviteOutcome dismissOutcome,
      OrdinaryLogoutOutcome ordinaryLogoutOutcome,
      WorkspaceInviteSnapshot mismatchWorkspace,
      SwitchAccountOutcome switchAccountOutcome,
      WorkspaceInviteSnapshot matchedWorkspace,
      DuplicateAliasRecoveryOutcome duplicateRecovery,
      String restrictedRawToken,
      ImmutableList<String> mintedRawTokens,
      ImmutableList<String> intermediateSevereConsoleErrors) {

    @Override
    public String toString() {
      return "BrowserEdgeJourney[restrictedRawToken=[REDACTED], mintedRawTokens=[REDACTED:"
          + mintedRawTokens.size()
          + "]]";
    }
  }
}

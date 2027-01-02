package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.authenticateViaHttpOidc;
import static org.larpconnect.tayt.integration.cucumber.StudioStepAssertions.requireRecorded;

import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

final class StudioApprovalBrowserFlows {

  static final String SHARED_REJECTION_REASON = "Please submit under your full troupe name.";
  static final String PRIVATE_REJECTION_REASON =
      "SECRET-MOD-TICKET-4242: internal duplicate triage";

  private StudioApprovalBrowserFlows() {}

  static ModerationBrowserJourney runFullModerationAndInviteApprovalJourney(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      String adminEmail,
      Duration timeout) {
    var browser = ComposeBrowserSupport.acquire(fixture);
    var firstSubmission = submitInitialRequestAsElena(fixture, browser, timeout);
    var firstRequestId = firstSubmission.updatedWorkspace().requests().getFirst().requestId();
    var adminRejectionPanel =
        signInAdminAndRejectFirstRequest(fixture, browser, adminEmail, firstRequestId, timeout);
    var adminHttpAfterReject =
        authenticateViaHttpOidc(
            fixture, "Ops Director", adminEmail, "google-sub-approval-browser-ops-01");
    var elenaHttp =
        authenticateViaHttpOidc(
            fixture, "Elena Moss", "elena.moss@example.org", "google-sub-approval-elena-01");
    var adminQueueAfterReject =
        StudioRequestApiHttpSupport.listStudioRequests(
            fixture, adminHttpAfterReject, false, null, 10, null);
    var elenaMineAfterReject =
        StudioRequestApiHttpSupport.listStudioRequests(fixture, elenaHttp, true, null, 10, null);
    var reuseAndInvite =
        inspectRejectionResubmitAndRedeemInvite(
            fixture, validator, browser, adminHttpAfterReject, timeout);
    var secondRequestId =
        reuseAndInvite.resubmittedWorkspace().requests().stream()
            .filter(card -> "PENDING".equals(card.state()))
            .findFirst()
            .orElseThrow()
            .requestId();
    var adminApprovalPanel =
        signInAdminAndApproveSecondRequest(fixture, browser, adminEmail, secondRequestId, timeout);
    var finalVerification = captureFinalElenaState(fixture, browser, elenaHttp, timeout);
    return new ModerationBrowserJourney(
        firstSubmission,
        firstRequestId,
        adminRejectionPanel,
        adminQueueAfterReject,
        elenaMineAfterReject,
        reuseAndInvite,
        secondRequestId,
        adminApprovalPanel,
        finalVerification);
  }

  private static ComposeStudioRequestBrowserSupport.StudioRequestBrowserSubmission
      submitInitialRequestAsElena(
          ServingStackFixture fixture, ComposeBrowserSupport browser, Duration timeout) {
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            "google-sub-approval-elena-01", "elena.moss@example.org", "Elena Moss", true, false));
    try (var session =
        ComposeAuthBrowserSupport.openAndSignInExpectingOnboarding(browser, timeout)) {
      var onboarded =
          ComposeProfileBrowserSupport.completeOnboarding(
              session, null, "she/her", null, null, timeout);
      assertThat(onboarded.severeConsoleErrors()).isEmpty();
      var initialWorkspace =
          ComposeStudioRequestBrowserSupport.awaitAndCaptureRequesterWorkspace(
              session.driver(), timeout);
      assertThat(initialWorkspace.studiosWorkspace().hasCreateStudioToggle()).isFalse();
      assertThat(initialWorkspace.hasRequestStudioToggle()).isTrue();
      assertThat(initialWorkspace.hasAdminRequestsPanel()).isFalse();
      return ComposeStudioRequestBrowserSupport.openRequestFormAndSubmit(
          session.driver(),
          "42 Lantern Guild!",
          null,
          "Chamber larps in Seattle",
          "Organizer of Solstice Run",
          timeout);
    }
  }

  private static ComposeAdminRequestPanelBrowserSupport.AdminRequestsPanelSnapshot
      signInAdminAndRejectFirstRequest(
          ServingStackFixture fixture,
          ComposeBrowserSupport browser,
          String adminEmail,
          String requestId,
          Duration timeout) {
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            "google-sub-approval-browser-ops-01", adminEmail, "Ops Director", true, false));
    try (var session =
        ComposeAuthBrowserSupport.openAndSignInExpectingOnboarding(browser, timeout)) {
      var onboarded =
          ComposeProfileBrowserSupport.completeOnboarding(
              session, null, "they/them", null, null, timeout);
      assertThat(onboarded.severeConsoleErrors()).isEmpty();
      var pendingPanel =
          ComposeAdminRequestPanelBrowserSupport.awaitAndCapturePanel(session.driver(), timeout);
      assertThat(pendingPanel.severeConsoleErrors()).isEmpty();
      assertThat(pendingPanel.requests())
          .anySatisfy(card -> {
            assertThat(card.requestId()).isEqualTo(requestId);
            assertThat(card.state()).isEqualTo("PENDING");
            assertThat(card.requesterName()).isEqualTo("Elena Moss");
            assertThat(card.requesterEmail()).isEqualTo("elena.moss@example.org");
            assertThat(card.requestNote()).isEqualTo("Organizer of Solstice Run");
          });
      return ComposeAdminRequestPanelBrowserSupport.rejectRequestInUiAndInspectAll(
          session.driver(), requestId, SHARED_REJECTION_REASON, PRIVATE_REJECTION_REASON, timeout);
    }
  }

  private static ReuseAndInviteRedemptionOutcome inspectRejectionResubmitAndRedeemInvite(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ComposeBrowserSupport browser,
      ProfileApiHttpSupport.AuthenticatedHttpUser adminHttp,
      Duration timeout) {
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            "google-sub-approval-elena-01", "elena.moss@example.org", "Elena Moss", true, false));
    ComposeStudioRequestBrowserSupport.RequesterWorkspaceSnapshot afterRejectDom;
    ComposeStudioRequestBrowserSupport.StudioRequestBrowserSubmission resubmission;
    try (var session =
        ComposeAuthBrowserSupport.openAndSignInExpectingWorkspace(browser, timeout)) {
      assertThat(
              requireRecorded(session.signedInView(), "Elena workspace view").severeConsoleErrors())
          .isEmpty();
      afterRejectDom =
          ComposeStudioRequestBrowserSupport.awaitAndCaptureRequesterWorkspace(
              session.driver(), timeout);
      resubmission =
          ComposeStudioRequestBrowserSupport.openRequestFormAndSubmit(
              session.driver(),
              "Lantern Guild Troupe",
              "lantern-guild",
              "Full troupe chamber larps",
              "Resubmitted with full troupe name",
              timeout);
    }
    var inviteResp =
        StudioInviteApiHttpSupport.createInvite(
            fixture, adminHttp, "elena.moss@example.org", "Approval Mode Sidecar Invite");
    var mintedInvite =
        StudioInviteStepAssertions.assertValidCreatedInvite(
            validator, inviteResp, "elena.moss@example.org", "Approval Mode Sidecar Invite");
    var magicLink =
        ComposeBrowserSupport.HAPROXY_INTERNAL_URL + "#invite=" + mintedInvite.rawToken();
    ComposeStudioInviteBrowserSnapshots.InviteRedemptionBrowserOutcome inviteRedemption;
    try (var inviteSession =
        ComposeStudioInviteBrowserSupport.openMagicLinkWhileSignedOut(
            browser, magicLink, timeout)) {
      var workspaceWithInvite =
          ComposeStudioInviteBrowserSupport.signInFromSignedOutExpectingWorkspace(
              inviteSession.driver(), timeout);
      assertThat(workspaceWithInvite.bannerStatus()).isEqualTo("USABLE");
      assertThat(workspaceWithInvite.studiosWorkspace().hasCreateStudioToggle()).isTrue();
      inviteRedemption =
          ComposeStudioInviteBrowserSupport.redeemInviteViaCreateStudioForm(
              inviteSession.driver(), "Starlight Sidecar", null, "Invited sidecar troupe", timeout);
    }
    return new ReuseAndInviteRedemptionOutcome(
        afterRejectDom, resubmission.updatedWorkspace(), inviteRedemption, mintedInvite.rawToken());
  }

  private static ComposeAdminRequestPanelBrowserSupport.AdminRequestsPanelSnapshot
      signInAdminAndApproveSecondRequest(
          ServingStackFixture fixture,
          ComposeBrowserSupport browser,
          String adminEmail,
          String secondRequestId,
          Duration timeout) {
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            "google-sub-approval-browser-ops-01", adminEmail, "Ops Director", true, false));
    try (var session =
        ComposeAuthBrowserSupport.openAndSignInExpectingWorkspace(browser, timeout)) {
      assertThat(
              requireRecorded(session.signedInView(), "admin workspace view").severeConsoleErrors())
          .isEmpty();
      return ComposeAdminRequestPanelBrowserSupport.approveRequestInUiAndInspectAll(
          session.driver(), secondRequestId, timeout);
    }
  }

  private static FinalElenaVerification captureFinalElenaState(
      ServingStackFixture fixture,
      ComposeBrowserSupport browser,
      ProfileApiHttpSupport.AuthenticatedHttpUser elenaHttp,
      Duration timeout) {
    var studioByAlias = StudioApiHttpSupport.fetchStudio(fixture, elenaHttp, "lantern-guild");
    var elenaMineStudios = StudioApiHttpSupport.listStudios(fixture, elenaHttp, true, 10, null);
    var elenaMineRequests =
        StudioRequestApiHttpSupport.listStudioRequests(fixture, elenaHttp, true, null, 10, null);
    var aliasStillReserved =
        ComposeStudioRequestDatabaseInspector.isAliasReserved(fixture, "lantern-guild");
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            "google-sub-approval-elena-01", "elena.moss@example.org", "Elena Moss", true, false));
    try (var session =
        ComposeAuthBrowserSupport.openAndSignInExpectingWorkspace(browser, timeout)) {
      var workspace =
          ComposeStudioRequestBrowserSupport.awaitAndCaptureRequesterWorkspace(
              session.driver(), timeout);
      return new FinalElenaVerification(
          studioByAlias, elenaMineStudios, elenaMineRequests, aliasStillReserved, workspace);
    }
  }

  @Immutable
  record ReuseAndInviteRedemptionOutcome(
      ComposeStudioRequestBrowserSupport.RequesterWorkspaceSnapshot afterRejectDom,
      ComposeStudioRequestBrowserSupport.RequesterWorkspaceSnapshot resubmittedWorkspace,
      ComposeStudioInviteBrowserSnapshots.InviteRedemptionBrowserOutcome inviteRedemption,
      String mintedRawInviteToken) {

    @Override
    public String toString() {
      return "ReuseAndInviteRedemptionOutcome[mintedRawInviteToken=[REDACTED]]";
    }
  }

  @Immutable
  record FinalElenaVerification(
      HttpProbeResponse studioByAliasResponse,
      HttpProbeResponse elenaMineStudiosResponse,
      HttpProbeResponse elenaMineRequestsResponse,
      boolean aliasReservedForApprovedStudio,
      ComposeStudioRequestBrowserSupport.RequesterWorkspaceSnapshot finalWorkspace) {}

  @Immutable
  record ModerationBrowserJourney(
      ComposeStudioRequestBrowserSupport.StudioRequestBrowserSubmission firstSubmission,
      String firstRequestId,
      ComposeAdminRequestPanelBrowserSupport.AdminRequestsPanelSnapshot adminAfterRejectPanel,
      HttpProbeResponse adminQueueAfterRejectResponse,
      HttpProbeResponse elenaMineAfterRejectResponse,
      ReuseAndInviteRedemptionOutcome reuseAndInvite,
      String secondRequestId,
      ComposeAdminRequestPanelBrowserSupport.AdminRequestsPanelSnapshot adminAfterApprovePanel,
      FinalElenaVerification finalVerification) {}
}

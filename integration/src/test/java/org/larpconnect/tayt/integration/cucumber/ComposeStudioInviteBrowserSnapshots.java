package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.Nullable;

final class ComposeStudioInviteBrowserSnapshots {

  private ComposeStudioInviteBrowserSnapshots() {}

  @Immutable
  record SignedOutInviteSnapshot(
      String currentUrl,
      @Nullable String pendingTokenInSessionStorage,
      boolean hasSignedOutView,
      boolean hasGoogleLoginLink,
      boolean hasInviteBanner,
      @Nullable String bannerStatus,
      @Nullable String bannerMessage,
      boolean hasDismissButton,
      ImmutableList<String> severeConsoleErrors) {

    @Override
    public String toString() {
      return "SignedOutInviteSnapshot[currentUrl="
          + currentUrl
          + ", pendingTokenInSessionStorage="
          + (pendingTokenInSessionStorage == null ? "null" : "[REDACTED]")
          + ", bannerStatus="
          + bannerStatus
          + "]";
    }
  }

  @Immutable
  record OnboardingInviteSnapshot(
      String currentUrl,
      @Nullable String pendingTokenInSessionStorage,
      boolean hasOnboardingView,
      boolean hasInviteBanner,
      @Nullable String bannerStatus,
      @Nullable String bannerMessage,
      ImmutableList<String> severeConsoleErrors) {

    @Override
    public String toString() {
      return "OnboardingInviteSnapshot[currentUrl="
          + currentUrl
          + ", pendingTokenInSessionStorage="
          + (pendingTokenInSessionStorage == null ? "null" : "[REDACTED]")
          + ", bannerStatus="
          + bannerStatus
          + "]";
    }
  }

  @Immutable
  record WorkspaceInviteSnapshot(
      String currentUrl,
      @Nullable String pendingTokenInSessionStorage,
      boolean hasInviteBanner,
      @Nullable String bannerStatus,
      @Nullable String bannerMessage,
      @Nullable String bannerExpireTime,
      boolean hasSwitchAccountButton,
      boolean hasDismissButton,
      ComposeStudioBrowserSupport.WorkspaceStudiosSnapshot studiosWorkspace,
      ImmutableList<String> severeConsoleErrors) {

    @Override
    public String toString() {
      return "WorkspaceInviteSnapshot[currentUrl="
          + currentUrl
          + ", pendingTokenInSessionStorage="
          + (pendingTokenInSessionStorage == null ? "null" : "[REDACTED]")
          + ", bannerStatus="
          + bannerStatus
          + "]";
    }
  }

  @Immutable
  record SwitchAccountOutcome(
      boolean sessionCookieStillPresent, SignedOutInviteSnapshot signedOutInvite) {}

  @Immutable
  record OrdinaryLogoutOutcome(
      boolean sessionCookieStillPresent, SignedOutInviteSnapshot signedOutInvite) {}

  @Immutable
  record DismissInviteOutcome(
      @Nullable String pendingTokenInSessionStorage,
      boolean hasInviteBanner,
      ImmutableList<String> severeConsoleErrors) {

    @Override
    public String toString() {
      return "DismissInviteOutcome[pendingTokenInSessionStorage="
          + (pendingTokenInSessionStorage == null ? "null" : "[REDACTED]")
          + ", hasInviteBanner="
          + hasInviteBanner
          + "]";
    }
  }

  @Immutable
  record InviteRedemptionBrowserOutcome(
      String derivedAlias,
      boolean hadOwnerEmailInput,
      String successNotice,
      @Nullable String pendingTokenInSessionStorage,
      boolean hasInviteBanner,
      ComposeStudioBrowserSupport.WorkspaceStudiosSnapshot updatedWorkspace) {

    @Override
    public String toString() {
      return "InviteRedemptionBrowserOutcome[derivedAlias="
          + derivedAlias
          + ", pendingTokenInSessionStorage="
          + (pendingTokenInSessionStorage == null ? "null" : "[REDACTED]")
          + ", hasInviteBanner="
          + hasInviteBanner
          + "]";
    }
  }

  @Immutable
  record DuplicateAliasRecoveryOutcome(
      String duplicateErrorMessage,
      @Nullable String tokenAfterDuplicateError,
      boolean formStayedOpenAfterError,
      ImmutableList<String> unexpectedErrorsDuringConflict,
      InviteRedemptionBrowserOutcome retryOutcome) {

    @Override
    public String toString() {
      return "DuplicateAliasRecoveryOutcome[duplicateErrorMessage="
          + duplicateErrorMessage
          + ", tokenAfterDuplicateError="
          + (tokenAfterDuplicateError == null ? "null" : "[REDACTED]")
          + ", formStayedOpenAfterError="
          + formStayedOpenAfterError
          + "]";
    }
  }
}

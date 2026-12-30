package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;

final class StudioInviteApiProbeRecords {

  private StudioInviteApiProbeRecords() {}

  @Immutable
  record InviteOnlyPolicyBatch(
      HttpProbeResponse regularSession,
      HttpProbeResponse adminSession,
      HttpProbeResponse regularCreate,
      HttpProbeResponse adminCreate,
      StudioInviteStepAssertions.CreatedInviteSnapshot mintedInvite) {

    ImmutableList<String> mintedRawTokens() {
      return ImmutableList.of(mintedInvite.rawToken());
    }
  }

  @Immutable
  record AdminLifecycleBatch(
      StudioInviteStepAssertions.CreatedInviteSnapshot blankNormalizedInvite,
      StudioInviteStepAssertions.CreatedInviteSnapshot normalizedInvite,
      StudioInviteStepAssertions.CreatedInviteSnapshot activeInvite,
      StudioStepAssertions.StudioWireSnapshot cohortStudio,
      HttpProbeResponse page1,
      HttpProbeResponse page2,
      HttpProbeResponse revokeActiveFirst,
      HttpProbeResponse revokeActiveSecond,
      HttpProbeResponse revokeExpiredUnredeemed,
      HttpProbeResponse revokeRedeemed,
      HttpProbeResponse unauthMint,
      HttpProbeResponse unauthList,
      HttpProbeResponse unauthRevoke,
      HttpProbeResponse noCsrfMint,
      HttpProbeResponse noCsrfRevoke,
      HttpProbeResponse nonAdminMint,
      HttpProbeResponse nonAdminList,
      HttpProbeResponse nonAdminRevoke,
      HttpProbeResponse nonJsonMint,
      HttpProbeResponse nonJsonRevoke,
      HttpProbeResponse invalidLabelMint,
      HttpProbeResponse controlCharLabelMint,
      HttpProbeResponse invalidEmailMint,
      HttpProbeResponse invalidPageSizeList,
      ImmutableList<HttpProbeResponse> invalidPageTokenLists,
      HttpProbeResponse uuidV4Revoke,
      HttpProbeResponse malformedIdRevoke,
      HttpProbeResponse unknownUuidV7Revoke) {

    ImmutableList<String> mintedRawTokens() {
      return ImmutableList.of(
          blankNormalizedInvite.rawToken(), normalizedInvite.rawToken(), activeInvite.rawToken());
    }
  }

  @Immutable
  record InspectStatusBatch(
      HttpProbeResponse usableResp,
      HttpProbeResponse emailMismatchResp,
      HttpProbeResponse expiredResp,
      HttpProbeResponse alreadyRedeemedResp,
      HttpProbeResponse revokedResp,
      HttpProbeResponse expiredRedeemedResp,
      HttpProbeResponse expiredRevokedResp,
      HttpProbeResponse invalidTokenResp,
      HttpProbeResponse shortTokenInspectResp,
      HttpProbeResponse unauthInspect,
      HttpProbeResponse noCsrfInspect,
      HttpProbeResponse blankTokenInspect,
      HttpProbeResponse missingFieldInspect,
      ImmutableList<String> forbiddenPiiValues,
      ImmutableList<String> mintedRawTokens) {

    @Override
    public String toString() {
      return "InspectStatusBatch[mintedRawTokens=[REDACTED:" + mintedRawTokens.size() + "]]";
    }
  }

  @Immutable
  record RedemptionBoundaryBatch(
      HttpProbeResponse preOnboardingResp,
      HttpProbeResponse duplicateAliasResp,
      HttpProbeResponse inspectAfterRollback,
      HttpProbeResponse retrySuccessResp,
      HttpProbeResponse replayResp,
      HttpProbeResponse combinedTokenAndOwnerEmailResp,
      HttpProbeResponse malformedTokenRedeemResp,
      HttpProbeResponse emailMismatchResp,
      HttpProbeResponse unknownTokenResp,
      HttpProbeResponse expiredRedeemResp,
      HttpProbeResponse revokedRedeemResp,
      StudioInviteStepAssertions.CreatedInviteSnapshot unverifiedEmailInvite,
      HttpProbeResponse unverifiedEmailInspectResp,
      HttpProbeResponse unverifiedEmailRedeemResp,
      ImmutableList<HttpProbeResponse> concurrentResponses,
      ImmutableList<String> mintedRawTokens) {

    @Override
    public String toString() {
      return "RedemptionBoundaryBatch[mintedRawTokens=[REDACTED:" + mintedRawTokens.size() + "]]";
    }
  }

  @Immutable
  record CrossModeBatch(
      HttpProbeResponse adminOnlyRedeem,
      HttpProbeResponse sessionAtQuota,
      HttpProbeResponse quotaExemptRedeem,
      HttpProbeResponse sessionAfterBypass,
      HttpProbeResponse uninvitedOverQuota,
      ImmutableList<String> mintedRawTokens) {

    @Override
    public String toString() {
      return "CrossModeBatch[mintedRawTokens=[REDACTED:" + mintedRawTokens.size() + "]]";
    }
  }
}

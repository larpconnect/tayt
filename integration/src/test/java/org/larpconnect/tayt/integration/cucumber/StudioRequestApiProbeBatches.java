package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.util.UUID;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

final class StudioRequestApiProbeBatches {

  static final String RESERVED_LANTERN_ALIAS = "lantern-guild";

  private StudioRequestApiProbeBatches() {}

  static NegativeGuardBatch runNegativeGuards(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      ProfileApiHttpSupport.AuthenticatedHttpUser alice,
      ProfileApiHttpSupport.AuthenticatedHttpUser unOnboardedCara) {
    var unknownId = StudioRequestApiHttpSupport.UNKNOWN_REQUEST_UUID_V7;
    var unauthProbes =
        ImmutableList.of(
            StudioRequestApiHttpSupport.createStudioRequestUnauthenticated(
                fixture, "Unauth Guild", "unauth-guild"),
            StudioRequestApiHttpSupport.listStudioRequestsUnauthenticated(fixture),
            StudioRequestApiHttpSupport.cancelStudioRequestUnauthenticated(fixture, unknownId),
            StudioRequestApiHttpSupport.approveStudioRequestUnauthenticated(fixture, unknownId),
            StudioRequestApiHttpSupport.rejectStudioRequestUnauthenticated(fixture, unknownId));
    var forbiddenProbes =
        ImmutableList.of(
            StudioRequestApiHttpSupport.createStudioRequestWithoutCsrf(
                fixture, alice, "No Csrf Guild", "no-csrf-guild"),
            StudioRequestApiHttpSupport.cancelStudioRequestWithoutCsrf(fixture, alice, unknownId),
            StudioRequestApiHttpSupport.approveStudioRequestWithoutCsrf(fixture, admin, unknownId),
            StudioRequestApiHttpSupport.rejectStudioRequestWithoutCsrf(fixture, admin, unknownId),
            StudioRequestApiHttpSupport.createStudioRequest(
                fixture, unOnboardedCara, "Cara Pre Onboard", "cara-pre-onboard", null, null),
            StudioRequestApiHttpSupport.createStudioRequest(
                fixture, admin, "Admin Should Direct Create", "admin-direct-only", null, null),
            StudioRequestApiHttpSupport.listStudioRequests(fixture, alice, false, null, null, null),
            StudioRequestApiHttpSupport.approveStudioRequest(fixture, alice, unknownId),
            StudioRequestApiHttpSupport.rejectStudioRequest(fixture, alice, unknownId, null, null));
    var unsupportedMedia =
        StudioRequestApiHttpSupport.createStudioRequestUnsupportedMediaType(fixture, alice);
    var badRequestProbes = buildBadRequestProbes(fixture, admin, alice);
    var notFoundProbes =
        ImmutableList.of(
            StudioRequestApiHttpSupport.cancelStudioRequest(fixture, alice, unknownId),
            StudioRequestApiHttpSupport.approveStudioRequest(fixture, admin, unknownId),
            StudioRequestApiHttpSupport.rejectStudioRequest(fixture, admin, unknownId, null, null));
    return new NegativeGuardBatch(
        unauthProbes, forbiddenProbes, unsupportedMedia, badRequestProbes, notFoundProbes);
  }

  static QuotaAndAliasBatch runQuotaReservationAndCancelFlow(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      String bootstrapAdminEmail,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      ProfileApiHttpSupport.AuthenticatedHttpUser alice,
      ProfileApiHttpSupport.AuthenticatedHttpUser bob) {
    var perUserCapRace =
        StudioRequestApiHttpSupport.sendConcurrentStudioRequests(
            fixture,
            ImmutableList.of(
                new StudioRequestApiHttpSupport.ConcurrentRequestAttempt(
                    alice, "Alice Race One", "alice-race-one", null, null),
                new StudioRequestApiHttpSupport.ConcurrentRequestAttempt(
                    alice, "Alice Race Two", "alice-race-two", null, null)));
    var raceWinner =
        StudioRequestStepAssertions.assertConcurrentRequestRaceOutcome(
            validator, perUserCapRace, 2);
    var sessionWithOpenSlotUsed = StudioApiHttpSupport.fetchSession(fixture, alice);
    var cancelRaceWinner =
        StudioRequestApiHttpSupport.cancelStudioRequest(
            fixture, alice, raceWinner.requestId().toString());
    var aliceLanternCreate =
        StudioRequestApiHttpSupport.createStudioRequest(
            fixture,
            alice,
            "  Lantern Guild  ",
            RESERVED_LANTERN_ALIAS,
            " Chamber larps\r\nSecond line ",
            " Monthly runs in Seattle\r\n ");
    var aliceLantern =
        StudioRequestStepAssertions.assertValidCreatedStudioRequest(
            validator,
            aliceLanternCreate,
            "Lantern Guild",
            RESERVED_LANTERN_ALIAS,
            "Chamber larps\nSecond line",
            "Monthly runs in Seattle");
    var crossTableConflicts =
        probePendingAliasCrossTableConflicts(fixture, validator, admin, bob, aliceLantern);
    var cancelAndReuse =
        cancelAliceLanternAndReuse(fixture, validator, alice, bob, aliceLantern.requestId());
    var combinedQuota =
        probeCombinedOwnershipAndOpenRequestCap(fixture, bootstrapAdminEmail, admin, alice);
    return new QuotaAndAliasBatch(
        sessionWithOpenSlotUsed,
        raceWinner,
        cancelRaceWinner,
        aliceLantern,
        crossTableConflicts,
        cancelAndReuse,
        combinedQuota);
  }

  private static PendingAliasConflictProbes probePendingAliasCrossTableConflicts(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      ProfileApiHttpSupport.AuthenticatedHttpUser bob,
      StudioRequestStepAssertions.StudioRequestWireSnapshot aliceLantern) {
    var reservedWhilePending =
        ComposeStudioRequestDatabaseInspector.isAliasReserved(fixture, RESERVED_LANTERN_ALIAS);
    var bobDuplicateRequest =
        StudioRequestApiHttpSupport.createStudioRequest(
            fixture, bob, "Bob Lantern", RESERVED_LANTERN_ALIAS, null, null);
    var adminDuplicateDirectCreate =
        StudioApiHttpSupport.createStudio(
            fixture, admin, "Admin Lantern", RESERVED_LANTERN_ALIAS, null, null);
    var mintedInviteResp =
        StudioInviteApiHttpSupport.createInvite(
            fixture, admin, bob.email(), "Pending Alias Rollback Check");
    var mintedInvite =
        StudioInviteStepAssertions.assertValidCreatedInvite(
            validator, mintedInviteResp, bob.email(), "Pending Alias Rollback Check");
    var inviteDuplicateCreate =
        StudioApiHttpSupport.createStudio(
            fixture,
            bob,
            "Invited Lantern",
            RESERVED_LANTERN_ALIAS,
            null,
            null,
            mintedInvite.rawToken());
    var inviteAfterConflict =
        ComposeStudioInviteDatabaseInspector.inspectInviteById(
            fixture, mintedInvite.invite().inviteId());
    var bobForbiddenCancel =
        StudioRequestApiHttpSupport.cancelStudioRequest(
            fixture, bob, aliceLantern.requestId().toString());
    return new PendingAliasConflictProbes(
        reservedWhilePending,
        bobDuplicateRequest,
        adminDuplicateDirectCreate,
        inviteDuplicateCreate,
        inviteAfterConflict,
        mintedInvite.rawToken(),
        bobForbiddenCancel);
  }

  private static CancelAndReuseProbes cancelAliceLanternAndReuse(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ProfileApiHttpSupport.AuthenticatedHttpUser alice,
      ProfileApiHttpSupport.AuthenticatedHttpUser bob,
      UUID aliceLanternId) {
    var aliceCancel =
        StudioRequestApiHttpSupport.cancelStudioRequest(fixture, alice, aliceLanternId.toString());
    var aliceDoubleCancel =
        StudioRequestApiHttpSupport.cancelStudioRequest(fixture, alice, aliceLanternId.toString());
    var reservedAfterCancel =
        ComposeStudioRequestDatabaseInspector.isAliasReserved(fixture, RESERVED_LANTERN_ALIAS);
    var historicalRequestCount =
        ComposeStudioRequestDatabaseInspector.countRequestsByRequestedAlias(
            fixture, RESERVED_LANTERN_ALIAS);
    var sessionAfterCancel = StudioApiHttpSupport.fetchSession(fixture, alice);
    var bobReuseCreate =
        StudioRequestApiHttpSupport.createStudioRequest(
            fixture, bob, "Bob Reclaimed Lantern", RESERVED_LANTERN_ALIAS, null, null);
    var bobReclaimed =
        StudioRequestStepAssertions.assertValidCreatedStudioRequest(
            validator, bobReuseCreate, "Bob Reclaimed Lantern", RESERVED_LANTERN_ALIAS, null, null);
    return new CancelAndReuseProbes(
        aliceCancel,
        aliceDoubleCancel,
        reservedAfterCancel,
        historicalRequestCount,
        sessionAfterCancel,
        bobReclaimed);
  }

  private static CombinedOwnershipCapProbes probeCombinedOwnershipAndOpenRequestCap(
      ServingStackFixture fixture,
      String bootstrapAdminEmail,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      ProfileApiHttpSupport.AuthenticatedHttpUser alice) {
    var delegatedStudio =
        StudioApiHttpSupport.createStudio(
            fixture, admin, "Alice Owned One", "alice-owned-one", null, alice.email());
    var sessionWithOneOwned = StudioApiHttpSupport.fetchSession(fixture, alice);
    var aliceSecondSlotRequest =
        StudioRequestApiHttpSupport.createStudioRequest(
            fixture, alice, "Alice Pending Two", "alice-pending-two", null, null);
    ComposeStudioConfigSupport.ensureConfig(
        fixture, ComposeStudioConfigSupport.adminApprovalConfig(bootstrapAdminEmail, 2, 2));
    var sessionAtCombinedCap = StudioApiHttpSupport.fetchSession(fixture, alice);
    var overCombinedCapRequest =
        StudioRequestApiHttpSupport.createStudioRequest(
            fixture, alice, "Alice Over Combined Cap", "alice-over-combined", null, null);
    var aliceMinePage1 =
        StudioRequestApiHttpSupport.listStudioRequests(fixture, alice, true, null, 2, null);
    var adminFilteredPending =
        StudioRequestApiHttpSupport.listStudioRequests(fixture, admin, false, "PENDING", 10, null);
    return new CombinedOwnershipCapProbes(
        delegatedStudio,
        sessionWithOneOwned,
        aliceSecondSlotRequest,
        sessionAtCombinedCap,
        overCombinedCapRequest,
        aliceMinePage1,
        adminFilteredPending);
  }

  private static ImmutableList<HttpProbeResponse> buildBadRequestProbes(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      ProfileApiHttpSupport.AuthenticatedHttpUser alice) {
    return ImmutableList.of(
        StudioRequestApiHttpSupport.createStudioRequest(
            fixture,
            alice,
            "Bad Alias",
            StudioApiHttpSupport.INVALID_LEADING_DIGIT_ALIAS,
            null,
            null),
        StudioRequestApiHttpSupport.createStudioRequest(
            fixture,
            alice,
            "Reserved Alias",
            StudioRequestApiHttpSupport.INVALID_RESERVED_REQUESTS_ALIAS,
            null,
            null),
        StudioRequestApiHttpSupport.createStudioRequest(
            fixture,
            alice,
            "Uuid Alias",
            StudioApiHttpSupport.INVALID_HYPHENATED_UUID_ALIAS,
            null,
            null),
        StudioRequestApiHttpSupport.createStudioRequest(
            fixture,
            alice,
            "Compact Uuid Alias",
            StudioApiHttpSupport.INVALID_COMPACT_UUID_ALIAS,
            null,
            null),
        StudioRequestApiHttpSupport.createStudioRequest(
            fixture, alice, "Bidi\u202EName", "bidi-req-name", null, null),
        StudioRequestApiHttpSupport.createStudioRequest(
            fixture, alice, "Valid Name", "c1-req-note", null, "Note\u0085Bad"),
        StudioRequestApiHttpSupport.listStudioRequests(fixture, alice, true, "BOGUS", null, null),
        StudioRequestApiHttpSupport.listStudioRequests(fixture, alice, true, null, 0, null),
        StudioRequestApiHttpSupport.listStudioRequests(
            fixture, alice, true, null, null, StudioInviteApiHttpSupport.TAMPERED_PAGE_TOKEN),
        StudioRequestApiHttpSupport.cancelStudioRequest(
            fixture, alice, StudioRequestApiHttpSupport.NON_UUID_V7_REQUEST_ID),
        StudioRequestApiHttpSupport.approveStudioRequest(
            fixture, admin, StudioRequestApiHttpSupport.MALFORMED_REQUEST_ID),
        StudioRequestApiHttpSupport.rejectStudioRequest(
            fixture, admin, StudioRequestApiHttpSupport.NON_UUID_V7_REQUEST_ID, null, null));
  }

  @Immutable
  record NegativeGuardBatch(
      ImmutableList<HttpProbeResponse> unauthenticatedResponses,
      ImmutableList<HttpProbeResponse> forbiddenResponses,
      HttpProbeResponse unsupportedMediaResponse,
      ImmutableList<HttpProbeResponse> badRequestResponses,
      ImmutableList<HttpProbeResponse> notFoundResponses) {}

  @Immutable
  record PendingAliasConflictProbes(
      boolean aliasReservedWhilePending,
      HttpProbeResponse bobDuplicateRequest,
      HttpProbeResponse adminDuplicateDirectCreate,
      HttpProbeResponse inviteDuplicateCreate,
      ComposeStudioInviteDatabaseInspector.PersistedStudioInviteSnapshot inviteAfterConflict,
      String mintedRawInviteToken,
      HttpProbeResponse bobForbiddenCancel) {

    @Override
    public String toString() {
      return "PendingAliasConflictProbes[aliasReservedWhilePending="
          + aliasReservedWhilePending
          + ", mintedRawInviteToken=[REDACTED]]";
    }
  }

  @Immutable
  record CancelAndReuseProbes(
      HttpProbeResponse aliceCancelResponse,
      HttpProbeResponse aliceDoubleCancelResponse,
      boolean aliasReservedAfterCancel,
      int historicalRequestRowsForAlias,
      HttpProbeResponse aliceSessionAfterCancel,
      StudioRequestStepAssertions.StudioRequestWireSnapshot bobReclaimedRequest) {}

  @Immutable
  record CombinedOwnershipCapProbes(
      HttpProbeResponse delegatedStudioCreate,
      HttpProbeResponse sessionWithOneOwned,
      HttpProbeResponse aliceSecondSlotRequest,
      HttpProbeResponse sessionAtCombinedCap,
      HttpProbeResponse overCombinedCapRequest,
      HttpProbeResponse aliceMinePage1,
      HttpProbeResponse adminFilteredPending) {}

  @Immutable
  record QuotaAndAliasBatch(
      HttpProbeResponse sessionWithOpenSlotUsed,
      StudioRequestStepAssertions.StudioRequestWireSnapshot raceWinner,
      HttpProbeResponse cancelRaceWinner,
      StudioRequestStepAssertions.StudioRequestWireSnapshot aliceLantern,
      PendingAliasConflictProbes pendingAliasConflicts,
      CancelAndReuseProbes cancelAndReuse,
      CombinedOwnershipCapProbes combinedQuota) {}
}

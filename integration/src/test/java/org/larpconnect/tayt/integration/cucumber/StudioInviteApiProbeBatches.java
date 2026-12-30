package org.larpconnect.tayt.integration.cucumber;

import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.authenticateViaHttpOidc;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.integration.cucumber.StudioInviteApiProbeRecords.AdminLifecycleBatch;
import org.larpconnect.tayt.integration.cucumber.StudioInviteApiProbeRecords.CrossModeBatch;
import org.larpconnect.tayt.integration.cucumber.StudioInviteApiProbeRecords.InspectStatusBatch;
import org.larpconnect.tayt.integration.cucumber.StudioInviteApiProbeRecords.RedemptionBoundaryBatch;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

final class StudioInviteApiProbeBatches {

  static final String UNVERIFIED_CARA_EMAIL = "cara.unverified@example.org";
  static final String UNVERIFIED_INVITE_LABEL = "Unverified Email Invite";

  private StudioInviteApiProbeBatches() {}

  static ProfileApiHttpSupport.AuthenticatedHttpUser authenticateAndOnboard(
      ServingStackFixture fixture, String displayName, String email, String subject) {
    var user = authenticateViaHttpOidc(fixture, displayName, email, subject);
    StudioApiHttpSupport.completeOnboardingViaHttp(fixture, user, displayName);
    return user;
  }

  static StudioInviteStepAssertions.CreatedInviteSnapshot mintInvite(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      @Nullable String restrictedEmail,
      @Nullable String label) {
    var resp = StudioInviteApiHttpSupport.createInvite(fixture, admin, restrictedEmail, label);
    return StudioInviteStepAssertions.assertValidCreatedInvite(
        validator, resp, restrictedEmail, label);
  }

  static AdminLifecycleBatch executeAdminLifecycleBatch(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      ProfileApiHttpSupport.AuthenticatedHttpUser bob) {
    var invite1 = mintBlankNormalized(fixture, validator, admin);
    var invite2 = mintEmailAndLabelNormalized(fixture, validator, admin);
    var invite3 = mintInvite(fixture, validator, admin, null, "Active Three");
    var redeemedStudioResp =
        StudioApiHttpSupport.createStudio(
            fixture, bob, "Cohort Guild", "cohort-guild", null, null, invite2.rawToken());
    var cohortStudio =
        StudioStepAssertions.assertValidCreatedStudio(
            validator, redeemedStudioResp, "Cohort Guild", "cohort-guild", null, true);
    ComposeStudioInviteDatabaseInspector.expireInviteById(fixture, invite1.invite().inviteId());
    return collectPaginationRevokeAndGuards(
        fixture, admin, bob, invite1, invite2, invite3, cohortStudio);
  }

  static InspectStatusBatch executeInspectBatch(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      ProfileApiHttpSupport.AuthenticatedHttpUser alice,
      ProfileApiHttpSupport.AuthenticatedHttpUser bob) {
    final var restricted =
        mintInvite(fixture, validator, admin, "alice.vane@example.org", "VIP Alice");
    var expiredOnly =
        mintInvite(fixture, validator, admin, "other.only@example.org", "Expired Label");
    ComposeStudioInviteDatabaseInspector.expireInviteById(fixture, expiredOnly.invite().inviteId());
    var redeemed = mintInvite(fixture, validator, admin, null, "Redeemed Label");
    StudioStepAssertions.assertValidCreatedStudio(
        validator,
        StudioApiHttpSupport.createStudio(
            fixture, alice, "Inspect Guild", "inspect-guild", null, null, redeemed.rawToken()),
        "Inspect Guild",
        "inspect-guild",
        null,
        true);
    var revoked = mintInvite(fixture, validator, admin, null, "Revoked Label");
    StudioInviteStepAssertions.assertValidRevokedInvite(
        validator,
        StudioInviteApiHttpSupport.revokeInvite(
            fixture, admin, revoked.invite().inviteId().toString()),
        revoked.invite().inviteId());
    return collectInspectResponses(fixture, alice, bob, restricted, expiredOnly, redeemed, revoked);
  }

  static RedemptionBoundaryBatch executeRedemptionBoundaryBatch(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      ProfileApiHttpSupport.AuthenticatedHttpUser cara) {
    StudioStepAssertions.assertValidCreatedStudio(
        validator,
        StudioApiHttpSupport.createStudio(fixture, admin, "Taken Guild", "taken-guild", null, null),
        "Taken Guild",
        "taken-guild",
        null,
        true);
    var caraInvite = mintInvite(fixture, validator, admin, "cara.lin@example.org", "Cara Invite");
    var preOnboardingResp =
        StudioApiHttpSupport.createStudio(
            fixture, cara, "Early Guild", "early-guild", null, null, caraInvite.rawToken());
    StudioApiHttpSupport.completeOnboardingViaHttp(fixture, cara, "Cara Lin");
    var duplicateAliasResp =
        StudioApiHttpSupport.createStudio(
            fixture, cara, "Taken Guild", "taken-guild", null, null, caraInvite.rawToken());
    var inspectAfterRollback =
        StudioInviteApiHttpSupport.inspectInvite(fixture, cara, caraInvite.rawToken());
    var retryResp =
        StudioApiHttpSupport.createStudio(
            fixture, cara, "Cara Studio", "cara-studio", null, null, caraInvite.rawToken());
    var replayResp =
        StudioApiHttpSupport.createStudio(
            fixture, cara, "Cara Replay", "cara-replay", null, null, caraInvite.rawToken());
    var terminal = executeTerminalAndConcurrentProbes(fixture, validator, admin, cara, caraInvite);
    var unverified = executeUnverifiedEmailProbe(fixture, validator, admin, cara);
    var mintedRawTokens =
        ImmutableList.<String>builder()
            .add(caraInvite.rawToken())
            .addAll(terminal.mintedRawTokens())
            .add(unverified.invite().rawToken())
            .build();
    return new RedemptionBoundaryBatch(
        preOnboardingResp,
        duplicateAliasResp,
        inspectAfterRollback,
        retryResp,
        replayResp,
        terminal.combinedTokenAndOwnerEmailResp(),
        terminal.malformedTokenRedeemResp(),
        terminal.emailMismatchResp(),
        terminal.unknownTokenResp(),
        terminal.expiredRedeemResp(),
        terminal.revokedRedeemResp(),
        unverified.invite(),
        unverified.inspectResp(),
        unverified.redeemResp(),
        terminal.concurrentResponses(),
        mintedRawTokens);
  }

  static CrossModeBatch executeCrossModeBatch(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      String bootstrapEmail,
      String regularName,
      String regularEmail,
      String regularSubject) {
    ComposeStudioConfigSupport.ensureConfig(
        fixture, ComposeStudioConfigSupport.adminOnlyConfig(bootstrapEmail));
    var admin = authenticateAndOnboard(fixture, "Ops Director", bootstrapEmail, "sub-xm-admin");
    var dana = authenticateAndOnboard(fixture, regularName, regularEmail, regularSubject);
    var adminOnlyInvite = mintInvite(fixture, validator, admin, regularEmail, "AdminOnly Invite");
    var adminOnlyRedeem =
        StudioApiHttpSupport.createStudio(
            fixture,
            dana,
            "Admin Mode Studio",
            "admin-mode-studio",
            null,
            null,
            adminOnlyInvite.rawToken());
    ComposeStudioConfigSupport.ensureConfig(
        fixture, ComposeStudioConfigSupport.selfServeConfig(1, bootstrapEmail, null));
    var danaSelfServe = authenticateViaHttpOidc(fixture, regularName, regularEmail, regularSubject);
    var adminSelfServe =
        authenticateViaHttpOidc(fixture, "Ops Director", bootstrapEmail, "sub-xm-admin");
    var sessionAtQuota = StudioApiHttpSupport.fetchSession(fixture, danaSelfServe);
    var selfServeInvite =
        mintInvite(fixture, validator, adminSelfServe, regularEmail, "Quota Bypass");
    var quotaExemptRedeem =
        StudioApiHttpSupport.createStudio(
            fixture,
            danaSelfServe,
            "Quota Bypass Guild",
            "quota-bypass-guild",
            null,
            null,
            selfServeInvite.rawToken());
    var sessionAfterBypass = StudioApiHttpSupport.fetchSession(fixture, danaSelfServe);
    var uninvitedOverQuota =
        StudioApiHttpSupport.createStudio(
            fixture, danaSelfServe, "Over Quota Guild", "over-quota-guild", null, null);
    return new CrossModeBatch(
        adminOnlyRedeem,
        sessionAtQuota,
        quotaExemptRedeem,
        sessionAfterBypass,
        uninvitedOverQuota,
        ImmutableList.of(adminOnlyInvite.rawToken(), selfServeInvite.rawToken()));
  }

  private static StudioInviteStepAssertions.CreatedInviteSnapshot mintBlankNormalized(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin) {
    var resp = StudioInviteApiHttpSupport.createInvite(fixture, admin, "   ", "   ");
    return StudioInviteStepAssertions.assertValidCreatedInvite(validator, resp, null, null);
  }

  private static StudioInviteStepAssertions.CreatedInviteSnapshot mintEmailAndLabelNormalized(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin) {
    var resp =
        StudioInviteApiHttpSupport.createInvite(
            fixture, admin, "  Bob.Thorne@Example.ORG ", "  Cohort One  ");
    return StudioInviteStepAssertions.assertValidCreatedInvite(
        validator, resp, "bob.thorne@example.org", "Cohort One");
  }

  private static AdminLifecycleBatch collectPaginationRevokeAndGuards(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      ProfileApiHttpSupport.AuthenticatedHttpUser bob,
      StudioInviteStepAssertions.CreatedInviteSnapshot invite1,
      StudioInviteStepAssertions.CreatedInviteSnapshot invite2,
      StudioInviteStepAssertions.CreatedInviteSnapshot invite3,
      StudioStepAssertions.StudioWireSnapshot cohortStudio) {
    var page1 = StudioInviteApiHttpSupport.listInvites(fixture, admin, 2, null);
    var page1Token = ProfileStepAssertions.readNextPageToken(page1.body());
    var page2 = StudioInviteApiHttpSupport.listInvites(fixture, admin, 2, page1Token);
    var id3 = invite3.invite().inviteId().toString();
    var id1 = invite1.invite().inviteId().toString();
    var id2 = invite2.invite().inviteId().toString();
    var controlCharLabel = "Line1" + (char) 10 + "Line2";
    return new AdminLifecycleBatch(
        invite1,
        invite2,
        invite3,
        cohortStudio,
        page1,
        page2,
        StudioInviteApiHttpSupport.revokeInvite(fixture, admin, id3),
        StudioInviteApiHttpSupport.revokeInvite(fixture, admin, id3),
        StudioInviteApiHttpSupport.revokeInvite(fixture, admin, id1),
        StudioInviteApiHttpSupport.revokeInvite(fixture, admin, id2),
        StudioInviteApiHttpSupport.createInviteUnauthenticated(fixture),
        StudioInviteApiHttpSupport.listInvitesUnauthenticated(fixture),
        StudioInviteApiHttpSupport.revokeInviteUnauthenticated(fixture, id3),
        StudioInviteApiHttpSupport.createInviteWithoutCsrf(fixture, admin, null, "No Csrf"),
        StudioInviteApiHttpSupport.revokeInviteWithoutCsrf(fixture, admin, id3),
        StudioInviteApiHttpSupport.createInvite(fixture, bob, null, "Non Admin"),
        StudioInviteApiHttpSupport.listInvites(fixture, bob, null, null),
        StudioInviteApiHttpSupport.revokeInvite(fixture, bob, id3),
        StudioInviteApiHttpSupport.createInviteWithUnsupportedMediaType(fixture, admin),
        StudioInviteApiHttpSupport.revokeInviteWithoutJsonContentType(fixture, admin, id3),
        StudioInviteApiHttpSupport.createInvite(fixture, admin, null, "L".repeat(256)),
        StudioInviteApiHttpSupport.createInvite(fixture, admin, null, controlCharLabel),
        StudioInviteApiHttpSupport.createInvite(fixture, admin, "not-an-email", null),
        StudioInviteApiHttpSupport.listInvites(fixture, admin, 101, null),
        ImmutableList.of(
            StudioInviteApiHttpSupport.listInvites(
                fixture, admin, 20, StudioInviteApiHttpSupport.TAMPERED_PAGE_TOKEN),
            StudioInviteApiHttpSupport.listInvites(
                fixture, admin, 20, StudioInviteApiHttpSupport.JVM_OVERFLOW_PAGE_TOKEN),
            StudioInviteApiHttpSupport.listInvites(
                fixture, admin, 20, StudioInviteApiHttpSupport.PG_OVERFLOW_PAGE_TOKEN)),
        StudioInviteApiHttpSupport.revokeInvite(
            fixture, admin, StudioInviteApiHttpSupport.NON_UUID_V7_INVITE_ID),
        StudioInviteApiHttpSupport.revokeInvite(
            fixture, admin, StudioInviteApiHttpSupport.MALFORMED_INVITE_ID),
        StudioInviteApiHttpSupport.revokeInvite(
            fixture, admin, StudioInviteApiHttpSupport.UNKNOWN_INVITE_UUID_V7));
  }

  private static InspectStatusBatch collectInspectResponses(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser alice,
      ProfileApiHttpSupport.AuthenticatedHttpUser bob,
      StudioInviteStepAssertions.CreatedInviteSnapshot restricted,
      StudioInviteStepAssertions.CreatedInviteSnapshot expiredOnly,
      StudioInviteStepAssertions.CreatedInviteSnapshot redeemed,
      StudioInviteStepAssertions.CreatedInviteSnapshot revoked) {
    var usable = StudioInviteApiHttpSupport.inspectInvite(fixture, alice, restricted.rawToken());
    var mismatch = StudioInviteApiHttpSupport.inspectInvite(fixture, bob, restricted.rawToken());
    var expired = StudioInviteApiHttpSupport.inspectInvite(fixture, alice, expiredOnly.rawToken());
    var redeemedResp = StudioInviteApiHttpSupport.inspectInvite(fixture, bob, redeemed.rawToken());
    var revokedResp = StudioInviteApiHttpSupport.inspectInvite(fixture, bob, revoked.rawToken());
    ComposeStudioInviteDatabaseInspector.expireInviteById(fixture, redeemed.invite().inviteId());
    ComposeStudioInviteDatabaseInspector.expireInviteById(fixture, revoked.invite().inviteId());
    var expiredRedeemed =
        StudioInviteApiHttpSupport.inspectInvite(fixture, bob, redeemed.rawToken());
    var expiredRevoked = StudioInviteApiHttpSupport.inspectInvite(fixture, bob, revoked.rawToken());
    var unknown =
        StudioInviteApiHttpSupport.inspectInvite(
            fixture, alice, StudioInviteApiHttpSupport.UNKNOWN_INVITE_TOKEN);
    var shortToken =
        StudioInviteApiHttpSupport.inspectInvite(
            fixture, alice, StudioInviteApiHttpSupport.SHORT_PRINTABLE_INVITE_TOKEN);
    return new InspectStatusBatch(
        usable,
        mismatch,
        expired,
        redeemedResp,
        revokedResp,
        expiredRedeemed,
        expiredRevoked,
        unknown,
        shortToken,
        StudioInviteApiHttpSupport.inspectInviteUnauthenticated(fixture, restricted.rawToken()),
        StudioInviteApiHttpSupport.inspectInviteWithoutCsrf(fixture, alice, restricted.rawToken()),
        StudioInviteApiHttpSupport.inspectInviteRawBody(
            fixture, alice, "{\"inviteToken\":\"   \"}"),
        StudioInviteApiHttpSupport.inspectInviteRawBody(
            fixture, alice, StudioInviteApiHttpSupport.EMPTY_JSON_OBJECT),
        buildInspectForbiddenPiiValues(restricted),
        ImmutableList.of(
            restricted.rawToken(),
            expiredOnly.rawToken(),
            redeemed.rawToken(),
            revoked.rawToken()));
  }

  private static ImmutableList<String> buildInspectForbiddenPiiValues(
      StudioInviteStepAssertions.CreatedInviteSnapshot restricted) {
    return ImmutableList.of(
        "alice.vane@example.org",
        "bob.thorne@example.org",
        "other.only@example.org",
        "ops@example.org",
        "VIP Alice",
        "Expired Label",
        "Redeemed Label",
        "Revoked Label",
        restricted.invite().inviteId().toString(),
        restricted.rawToken());
  }

  private static TerminalAndConcurrentProbes executeTerminalAndConcurrentProbes(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      ProfileApiHttpSupport.AuthenticatedHttpUser cara,
      StudioInviteStepAssertions.CreatedInviteSnapshot caraInvite) {
    var otherRestricted =
        mintInvite(fixture, validator, admin, "other@example.org", "Restricted Other");
    var expiredInvite = mintInvite(fixture, validator, admin, null, "Expired Redeem");
    ComposeStudioInviteDatabaseInspector.expireInviteById(
        fixture, expiredInvite.invite().inviteId());
    var revokedInvite = mintAndRevoke(fixture, validator, admin);
    var concurrent = runConcurrentRaceProbes(fixture, validator, admin, cara);
    return new TerminalAndConcurrentProbes(
        StudioApiHttpSupport.createStudio(
            fixture,
            admin,
            "Conflict Combo",
            "conflict-combo",
            null,
            cara.email(),
            caraInvite.rawToken()),
        StudioApiHttpSupport.createStudio(
            fixture,
            cara,
            "Malformed Token",
            "malformed-token",
            null,
            null,
            StudioInviteApiHttpSupport.MALFORMED_INVITE_TOKEN),
        StudioApiHttpSupport.createStudio(
            fixture, cara, "Wrong Email", "wrong-email", null, null, otherRestricted.rawToken()),
        StudioApiHttpSupport.createStudio(
            fixture,
            cara,
            "Unknown Token",
            "unknown-token",
            null,
            null,
            StudioInviteApiHttpSupport.UNKNOWN_INVITE_TOKEN),
        StudioApiHttpSupport.createStudio(
            fixture, cara, "Expired Token", "expired-token", null, null, expiredInvite.rawToken()),
        StudioApiHttpSupport.createStudio(
            fixture, cara, "Revoked Token", "revoked-token", null, null, revokedInvite.rawToken()),
        concurrent.responses(),
        ImmutableList.of(
            otherRestricted.rawToken(),
            expiredInvite.rawToken(),
            revokedInvite.rawToken(),
            concurrent.raceRawToken()));
  }

  private static StudioInviteStepAssertions.CreatedInviteSnapshot mintAndRevoke(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin) {
    var revokedInvite = mintInvite(fixture, validator, admin, null, "Revoked Redeem");
    StudioInviteStepAssertions.assertValidRevokedInvite(
        validator,
        StudioInviteApiHttpSupport.revokeInvite(
            fixture, admin, revokedInvite.invite().inviteId().toString()),
        revokedInvite.invite().inviteId());
    return revokedInvite;
  }

  private static ConcurrentRaceResult runConcurrentRaceProbes(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      ProfileApiHttpSupport.AuthenticatedHttpUser cara) {
    var raceInvite = mintInvite(fixture, validator, admin, null, "Concurrent Race");
    var bob = authenticateAndOnboard(fixture, "Bob Racer", "bob.racer@example.org", "sub-race-bob");
    var attempts =
        ImmutableList.of(
            new StudioInviteApiHttpSupport.ConcurrentRedemptionAttempt(
                cara, "Race Cara", "race-cara", raceInvite.rawToken()),
            new StudioInviteApiHttpSupport.ConcurrentRedemptionAttempt(
                bob, "Race Bob", "race-bob", raceInvite.rawToken()));
    return new ConcurrentRaceResult(
        raceInvite.rawToken(),
        StudioInviteApiHttpSupport.sendConcurrentInviteRedemptions(fixture, attempts));
  }

  private static UnverifiedEmailProbe executeUnverifiedEmailProbe(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      ProfileApiHttpSupport.AuthenticatedHttpUser admin,
      ProfileApiHttpSupport.AuthenticatedHttpUser cara) {
    ComposeStudioInviteDatabaseInspector.insertUnverifiedEmailForUser(
        fixture, cara.email(), UNVERIFIED_CARA_EMAIL);
    var unverifiedInvite =
        mintInvite(fixture, validator, admin, UNVERIFIED_CARA_EMAIL, UNVERIFIED_INVITE_LABEL);
    var inspectResp =
        StudioInviteApiHttpSupport.inspectInvite(fixture, cara, unverifiedInvite.rawToken());
    var redeemResp =
        StudioApiHttpSupport.createStudio(
            fixture,
            cara,
            "Unverified Email Studio",
            "unverified-email-studio",
            null,
            null,
            unverifiedInvite.rawToken());
    return new UnverifiedEmailProbe(unverifiedInvite, inspectResp, redeemResp);
  }

  @Immutable
  private record ConcurrentRaceResult(
      String raceRawToken, ImmutableList<HttpProbeResponse> responses) {

    @Override
    public String toString() {
      return "ConcurrentRaceResult[raceRawToken=[REDACTED]]";
    }
  }

  @Immutable
  private record UnverifiedEmailProbe(
      StudioInviteStepAssertions.CreatedInviteSnapshot invite,
      HttpProbeResponse inspectResp,
      HttpProbeResponse redeemResp) {}

  @Immutable
  private record TerminalAndConcurrentProbes(
      HttpProbeResponse combinedTokenAndOwnerEmailResp,
      HttpProbeResponse malformedTokenRedeemResp,
      HttpProbeResponse emailMismatchResp,
      HttpProbeResponse unknownTokenResp,
      HttpProbeResponse expiredRedeemResp,
      HttpProbeResponse revokedRedeemResp,
      ImmutableList<HttpProbeResponse> concurrentResponses,
      ImmutableList<String> mintedRawTokens) {

    @Override
    public String toString() {
      return "TerminalAndConcurrentProbes[mintedRawTokens=[REDACTED:"
          + mintedRawTokens.size()
          + "]]";
    }
  }
}

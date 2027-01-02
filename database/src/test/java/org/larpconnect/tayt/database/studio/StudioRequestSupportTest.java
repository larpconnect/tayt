package org.larpconnect.tayt.database.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UserId;

final class StudioRequestSupportTest {
  private static final UserId ACTOR_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000110");
  private static final StudioRequestId REQUEST_ID =
      StudioRequestId.parse("01960b6a-7e20-7c10-8000-000000000111");
  private static final PublicUserId REQUESTER_PUBLIC_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440110");
  private static final PublicUserId ADMIN_PUBLIC_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440111");
  private static final PublicStudioId STUDIO_PUBLIC_ID =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440112");
  private static final StudioAlias ALIAS = StudioAlias.parse("lantern-guild");
  private static final Instant CREATED_AT = Instant.parse("2026-12-30T11:00:00Z");
  private static final Instant DECIDED_AT = Instant.parse("2026-12-30T12:00:00Z");

  @Test
  void studioRequestRecord_rejectedProjection_omitsAdminOnlyFieldsInToString() {
    var requesterRecord =
        requestWith(
            StudioRequestStatus.REJECTED,
            Optional.empty(),
            Optional.of(DECIDED_AT),
            Optional.empty(),
            Optional.of("Shared guidance"),
            Optional.empty(),
            Optional.empty());
    assertThat(requesterRecord.toString().toLowerCase(Locale.ROOT))
        .doesNotContain("private")
        .doesNotContain("requester")
        .doesNotContain("decided");
  }

  @Test
  void createAndRejectCommands_paddedAndPrivateInputs_normalizeTextsAndRedactPrivateReason() {

    var createCmd =
        new CreateStudioRequestCommand(
            ACTOR_ID,
            REQUEST_ID,
            "  Lantern Guild  ",
            ALIAS,
            Optional.of("  Chamber\r\nlarps  "),
            Optional.of("  Monthly\rruns  "),
            StudioCreationMode.ADMIN_APPROVAL,
            1,
            3,
            CREATED_AT);
    var blankOptionalsCmd =
        new CreateStudioRequestCommand(
            ACTOR_ID,
            REQUEST_ID,
            "Lantern Guild",
            ALIAS,
            Optional.of("   \r\n "),
            Optional.of("   "),
            StudioCreationMode.ADMIN_APPROVAL,
            1,
            3,
            CREATED_AT);

    assertThat(createCmd.displayName()).isEqualTo("Lantern Guild");
    assertThat(createCmd.description()).contains("Chamber\nlarps");
    assertThat(createCmd.requestNote()).contains("Monthly\nruns");
    assertThat(blankOptionalsCmd.description()).isEmpty();
    assertThat(blankOptionalsCmd.requestNote()).isEmpty();

    var rejectCmd =
        new RejectStudioRequestCommand(
            ACTOR_ID,
            REQUEST_ID,
            Optional.of("  Use full\r\ntroupe name  "),
            Optional.of("  Secret moderation ticket #42  "),
            DECIDED_AT);
    assertThat(rejectCmd.sharedReason()).contains("Use full\ntroupe name");
    assertThat(rejectCmd.privateReason()).contains("Secret moderation ticket #42");
    assertThat(rejectCmd.toString())
        .contains("privateReason=Optional[[REDACTED]]")
        .doesNotContain("Secret moderation ticket #42");
  }

  @Test
  void adminStudioRequestRecord_validRejectedInput_normalizesIdentityAndRedactsPrivateReason() {
    var coreRejected =
        requestWith(
            StudioRequestStatus.REJECTED,
            Optional.empty(),
            Optional.of(DECIDED_AT),
            Optional.empty(),
            Optional.of("Shared feedback"),
            Optional.empty(),
            Optional.empty());
    var adminRejected =
        new AdminStudioRequestRecord(
            coreRejected,
            REQUESTER_PUBLIC_ID,
            "  Ada Lovelace ",
            "  Ada@Example.ORG ",
            Optional.of(ADMIN_PUBLIC_ID),
            Optional.of("  Mod@Example.ORG "),
            Optional.of("Confidential internal note"));

    assertThat(adminRejected.id()).isEqualTo(REQUEST_ID);
    assertThat(adminRejected.status()).isEqualTo(StudioRequestStatus.REJECTED);
    assertThat(adminRejected.createTime()).isEqualTo(CREATED_AT);
    assertThat(adminRejected.requesterDisplayName()).isEqualTo("Ada Lovelace");
    assertThat(adminRejected.requesterEmail()).isEqualTo("ada@example.org");
    assertThat(adminRejected.decidedByEmail()).contains("mod@example.org");
    assertThat(adminRejected.toString())
        .contains("privateReason=Optional[[REDACTED]]")
        .doesNotContain("Confidential internal note");
  }

  @Test
  void commandsOutcomesAndPageResults_invalidBoundsOrCounts_throw() {
    var oversizedNote = "n".repeat(StudioRequestDatabaseSupport.MAX_REQUEST_NOTE_LENGTH + 1);
    var oversizedShared = "s".repeat(StudioRequestDatabaseSupport.MAX_SHARED_REASON_LENGTH + 1);
    var oversizedPrivate = "p".repeat(StudioRequestDatabaseSupport.MAX_PRIVATE_REASON_LENGTH + 1);

    assertThatThrownBy(() ->
            new CreateStudioRequestCommand(
                ACTOR_ID,
                REQUEST_ID,
                "Lantern",
                ALIAS,
                Optional.empty(),
                Optional.of(oversizedNote),
                StudioCreationMode.ADMIN_APPROVAL,
                1,
                3,
                CREATED_AT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new CreateStudioRequestCommand(
                ACTOR_ID,
                REQUEST_ID,
                "Lantern",
                ALIAS,
                Optional.empty(),
                Optional.empty(),
                StudioCreationMode.ADMIN_APPROVAL,
                0,
                3,
                CREATED_AT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new RejectStudioRequestCommand(
                ACTOR_ID, REQUEST_ID, Optional.of(oversizedShared), Optional.empty(), DECIDED_AT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new RejectStudioRequestCommand(
                ACTOR_ID, REQUEST_ID, Optional.empty(), Optional.of(oversizedPrivate), DECIDED_AT))
        .isInstanceOf(IllegalArgumentException.class);
    assertInvalidQuotaAndPageRecords();
  }

  private static void assertInvalidQuotaAndPageRecords() {
    assertThatThrownBy(() -> new CreateStudioRequestOutcome.OpenRequestLimitReached(-1, 1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CreateStudioRequestOutcome.OpenRequestLimitReached(1, 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CreateStudioRequestOutcome.OwnershipQuotaReached(-1, 0, 3))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CreateStudioRequestOutcome.OwnershipQuotaReached(0, -1, 3))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CreateStudioRequestOutcome.OwnershipQuotaReached(1, 1, 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new StudioRequestOwnPageResult.Page(ImmutableList.of(), Optional.of(" ")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new StudioRequestAdminPageResult.Page(ImmutableList.of(), Optional.of(" ")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void studioRequestRecord_pendingInvariants_rejectTerminalTimestampsAndReasons() {
    assertThatThrownBy(() ->
            requestWith(
                StudioRequestStatus.PENDING,
                Optional.of(DECIDED_AT),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            requestWith(
                StudioRequestStatus.PENDING,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of("reason"),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void studioRequestRecord_approvedInvariants_rejectMissingStudioOrSkewedTimestamp() {
    var beforeCreate = CREATED_AT.minusSeconds(1);
    assertThatThrownBy(() ->
            requestWith(
                StudioRequestStatus.APPROVED,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(STUDIO_PUBLIC_ID),
                Optional.of(ALIAS)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            requestWith(
                StudioRequestStatus.APPROVED,
                Optional.of(beforeCreate),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(STUDIO_PUBLIC_ID),
                Optional.of(ALIAS)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            requestWith(
                StudioRequestStatus.APPROVED,
                Optional.of(DECIDED_AT),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(ALIAS)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            requestWith(
                StudioRequestStatus.APPROVED,
                Optional.of(DECIDED_AT),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(STUDIO_PUBLIC_ID),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void studioRequestRecord_rejectedAndCancelledInvariants_rejectInconsistentFields() {
    var beforeCreate = CREATED_AT.minusSeconds(1);
    assertThatThrownBy(() ->
            requestWith(
                StudioRequestStatus.REJECTED,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            requestWith(
                StudioRequestStatus.REJECTED,
                Optional.empty(),
                Optional.of(beforeCreate),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            requestWith(
                StudioRequestStatus.CANCELLED,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            requestWith(
                StudioRequestStatus.CANCELLED,
                Optional.empty(),
                Optional.empty(),
                Optional.of(beforeCreate),
                Optional.empty(),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void adminRecordInvariants_invalidAttributionOrPrivateReason_throwIllegalArgumentException() {
    var pending =
        requestWith(
            StudioRequestStatus.PENDING,
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());
    var approved =
        requestWith(
            StudioRequestStatus.APPROVED,
            Optional.of(DECIDED_AT),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.of(STUDIO_PUBLIC_ID),
            Optional.of(ALIAS));

    assertThatThrownBy(() ->
            adminWith(
                pending,
                "Ada",
                Optional.of(ADMIN_PUBLIC_ID),
                Optional.of("mod@example.org"),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> adminWith(approved, "Ada", Optional.empty(), Optional.empty(), Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            adminWith(
                approved,
                "Ada",
                Optional.of(ADMIN_PUBLIC_ID),
                Optional.of("mod@example.org"),
                Optional.of("Not allowed on APPROVED")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void adminRecordInvariants_blankControlOrOversizedDisplayName_throwIllegalArgumentException() {
    var pending =
        requestWith(
            StudioRequestStatus.PENDING,
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());
    assertThatThrownBy(
            () -> adminWith(pending, "   ", Optional.empty(), Optional.empty(), Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            adminWith(pending, "Bad\nName", Optional.empty(), Optional.empty(), Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            adminWith(
                pending,
                "a".repeat(StudioRequestDatabaseSupport.MAX_REQUESTER_DISPLAY_NAME_LENGTH + 1),
                Optional.empty(),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void computeStatusAndReloadGuards_validAndCorruptStates_enforceSingleStateAndPresentReload() {
    assertThat(StudioRequestDatabaseSupport.computeStatus(true, false, false, false))
        .isEqualTo(StudioRequestStatus.PENDING);
    assertThat(StudioRequestDatabaseSupport.computeStatus(false, true, false, false))
        .isEqualTo(StudioRequestStatus.APPROVED);
    assertThat(StudioRequestDatabaseSupport.computeStatus(false, false, true, false))
        .isEqualTo(StudioRequestStatus.REJECTED);
    assertThat(StudioRequestDatabaseSupport.computeStatus(false, false, false, true))
        .isEqualTo(StudioRequestStatus.CANCELLED);
    assertThatThrownBy(() -> StudioRequestDatabaseSupport.computeStatus(false, false, false, false))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> StudioRequestDatabaseSupport.computeStatus(true, true, false, false))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() ->
            StudioRequestDatabaseSupport.requireCancelledRequest(REQUEST_ID, Optional.empty()))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(
            () -> StudioRequestDatabaseSupport.requireApprovedRequest(REQUEST_ID, Optional.empty()))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(
            () -> StudioRequestDatabaseSupport.requireRejectedRequest(REQUEST_ID, Optional.empty()))
        .isInstanceOf(IllegalStateException.class);
  }

  private static AdminStudioRequestRecord adminWith(
      StudioRequestRecord core,
      String requesterDisplayName,
      Optional<PublicUserId> decidedByPublicId,
      Optional<String> decidedByEmail,
      Optional<String> privateReason) {
    return new AdminStudioRequestRecord(
        core,
        REQUESTER_PUBLIC_ID,
        requesterDisplayName,
        "ada@example.org",
        decidedByPublicId,
        decidedByEmail,
        privateReason);
  }

  private static StudioRequestRecord requestWith(
      StudioRequestStatus status,
      Optional<Instant> approveTime,
      Optional<Instant> rejectTime,
      Optional<Instant> cancelTime,
      Optional<String> sharedReason,
      Optional<PublicStudioId> studioPublicId,
      Optional<StudioAlias> studioAlias) {
    return new StudioRequestRecord(
        REQUEST_ID,
        status,
        "Lantern Guild",
        ALIAS,
        Optional.empty(),
        Optional.empty(),
        CREATED_AT,
        approveTime,
        rejectTime,
        cancelTime,
        sharedReason,
        studioPublicId,
        studioAlias);
  }
}

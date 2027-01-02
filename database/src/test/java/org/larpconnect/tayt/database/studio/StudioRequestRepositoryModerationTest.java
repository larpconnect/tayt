package org.larpconnect.tayt.database.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableMap;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.transaction.support.TransactionTemplate;

final class StudioRequestRepositoryModerationTest {
  private static final UserId REQUESTER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000130");
  private static final UserId OTHER_USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000131");
  private static final UserId ADMIN_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000132");
  private static final StudioRequestId REQUEST_ID =
      StudioRequestId.parse("01960b6a-7e20-7c10-8000-000000000133");
  private static final StudioId STUDIO_ID = StudioId.parse("01960b6a-7e20-7c10-8000-000000000134");
  private static final PublicStudioId STUDIO_PUBLIC_ID =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440134");
  private static final PublicUserId REQUESTER_PUBLIC_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440130");
  private static final PublicUserId ADMIN_PUBLIC_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440132");
  private static final StudioAlias ALIAS = StudioAlias.parse("lantern-guild");
  private static final Instant CREATED_AT = Instant.parse("2026-12-30T10:00:00Z");
  private static final Instant ACTION_AT = Instant.parse("2026-12-30T11:00:00Z");

  private RecordingTransactionManager adminTxManager = new RecordingTransactionManager();
  private RecordingJdbcClient adminJdbcClient = new RecordingJdbcClient(adminTxManager);
  private RecordingTransactionManager userTxManager = new RecordingTransactionManager();
  private RecordingJdbcClient userJdbcClient = new RecordingJdbcClient(userTxManager);

  @BeforeEach
  void setUp() {
    adminTxManager = new RecordingTransactionManager();
    adminJdbcClient = new RecordingJdbcClient(adminTxManager);
    userTxManager = new RecordingTransactionManager();
    userJdbcClient = new RecordingJdbcClient(userTxManager);
  }

  @Test
  void cancelRequest_notFoundNotOwnerAlreadyTerminalAndSuccess_releasesAliasAndClampsSkew() {
    var skewedCancel = CREATED_AT.minusSeconds(5);
    adminJdbcClient
        .enqueueEmptyQuery()
        .enqueueQueryRow(lockedRequestRow(REQUESTER_ID))
        .enqueueQueryRow(lockedRequestRow(REQUESTER_ID))
        .enqueueUpdate(0)
        .enqueueQueryRow(lockedRequestRow(REQUESTER_ID))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(cancelledRequesterRow(CREATED_AT))
        .enqueueQueryRow(lockedRequestRow(REQUESTER_ID))
        .enqueueUpdate(1)
        .enqueueUpdate(0);
    var repository = createRepository();

    assertThat(repository.cancelRequest(REQUESTER_ID, REQUEST_ID, ACTION_AT))
        .isEqualTo(new CancelStudioRequestOutcome.NotFound());
    assertThat(repository.cancelRequest(OTHER_USER_ID, REQUEST_ID, ACTION_AT))
        .isEqualTo(new CancelStudioRequestOutcome.NotRequestOwner());
    assertThat(repository.cancelRequest(REQUESTER_ID, REQUEST_ID, ACTION_AT))
        .isEqualTo(new CancelStudioRequestOutcome.AlreadyTerminal());

    var cancelled =
        (CancelStudioRequestOutcome.Cancelled)
            repository.cancelRequest(REQUESTER_ID, REQUEST_ID, skewedCancel);
    assertThat(cancelled.request().status()).isEqualTo(StudioRequestStatus.CANCELLED);
    assertThat(cancelled.request().cancelTime()).contains(CREATED_AT);
    assertThat(cancelled.request().description()).contains("Chamber larps");
    assertThat(cancelled.request().requestNote()).contains("Seattle runs");

    assertThatThrownBy(() -> repository.cancelRequest(REQUESTER_ID, REQUEST_ID, ACTION_AT))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("reserved_studio_aliases");
    assertThat(adminTxManager.rollbackCount()).isEqualTo(1);
    assertCancelStatements();
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private void assertCancelStatements() {
    var statements = adminJdbcClient.executedStatements();
    assertThat(statements.get(4).sql())
        .contains("FROM tayt_admin.studio_requests")
        .contains("FOR NO KEY UPDATE")
        .doesNotContain("FOR UPDATE");
    assertThat(statements.get(5).sql())
        .contains("DELETE FROM tayt_admin.studio_request_open_aliases");
    assertThat(statements.get(6).sql()).contains("DELETE FROM tayt_admin.reserved_studio_aliases");
    assertThat(statements.get(6).namedParams()).containsEntry("alias", "lantern-guild");
    assertThat(statements.get(7).sql())
        .contains("INSERT INTO tayt_admin.studio_request_cancellations");
    assertThat(statements.get(7).namedParams())
        .containsEntry("cancelledAt", OffsetDateTime.ofInstant(CREATED_AT, ZoneOffset.UTC));
  }

  @Test
  void approveRequest_authMissingTerminalAndPending_enforcesGuardsAndKeepsReservedAlias() {
    adminJdbcClient
        .enqueueEmptyQuery()
        .enqueueScalar(1)
        .enqueueEmptyQuery()
        .enqueueScalar(1)
        .enqueueQueryRow(lockedRequestRow(REQUESTER_ID))
        .enqueueUpdate(0)
        .enqueueScalar(1)
        .enqueueQueryRow(lockedRequestRow(REQUESTER_ID))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(approvedAdminRow(ACTION_AT));
    var repository = createRepository();
    var command =
        new ApproveStudioRequestCommand(
            ADMIN_ID, REQUEST_ID, STUDIO_ID, STUDIO_PUBLIC_ID, ACTION_AT);

    assertThat(repository.approveRequest(command))
        .isEqualTo(new ApproveStudioRequestOutcome.NotInstanceAdmin());
    assertThat(repository.approveRequest(command))
        .isEqualTo(new ApproveStudioRequestOutcome.NotFound());
    assertThat(repository.approveRequest(command))
        .isEqualTo(new ApproveStudioRequestOutcome.AlreadyTerminal());

    var approved = (ApproveStudioRequestOutcome.Approved) repository.approveRequest(command);
    assertThat(approved.request().status()).isEqualTo(StudioRequestStatus.APPROVED);
    assertThat(approved.request().request().approvedStudioPublicId()).contains(STUDIO_PUBLIC_ID);
    assertThat(approved.request().request().approvedStudioAlias()).contains(ALIAS);
    assertThat(approved.request().decidedByPublicId()).contains(ADMIN_PUBLIC_ID);
    assertThat(approved.request().decidedByEmail()).contains("mod@example.org");
    assertApproveStatements();
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private void assertApproveStatements() {
    var statements = adminJdbcClient.executedStatements();
    var approvalTxStatements = statements.subList(6, statements.size());
    assertThat(approvalTxStatements)
        .noneMatch(stmt -> stmt.sql().contains("reserved_studio_aliases"))
        .noneMatch(stmt -> stmt.sql().contains("COUNT(*)"))
        .noneMatch(stmt -> stmt.sql().contains("FROM tayt_user.users\nWHERE id"));
    assertThat(approvalTxStatements.get(2).sql())
        .contains("DELETE FROM tayt_admin.studio_request_open_aliases");
    assertThat(approvalTxStatements.get(3).sql()).contains("INSERT INTO tayt_user.studios");
    assertThat(approvalTxStatements.get(4).sql())
        .contains("INSERT INTO tayt_user.studio_descriptions")
        .contains("FROM tayt_admin.studio_request_descriptions");
    assertThat(approvalTxStatements.get(5).sql()).contains("INSERT INTO tayt_user.studio_admins");
    assertThat(approvalTxStatements.get(5).namedParams())
        .containsEntry("userId", REQUESTER_ID.value());
    assertThat(approvalTxStatements.get(6).sql())
        .contains("INSERT INTO tayt_admin.studio_request_approvals");
    assertThat(approvalTxStatements.get(7).sql())
        .contains("INSERT INTO tayt_admin.studio_request_approval_actors");
    assertThat(approvalTxStatements.get(7).namedParams())
        .containsEntry("approvedByUserId", ADMIN_ID.value());
  }

  @Test
  void rejectRequest_authMissingTerminalAndPending_enforcesGuardsAndPersistsDualReasons() {
    enqueueRejectScenarios();
    var repository = createRepository();

    assertThat(
            repository.rejectRequest(
                new RejectStudioRequestCommand(
                    OTHER_USER_ID, REQUEST_ID, Optional.empty(), Optional.empty(), ACTION_AT)))
        .isEqualTo(new RejectStudioRequestOutcome.NotInstanceAdmin());
    assertThat(
            repository.rejectRequest(
                new RejectStudioRequestCommand(
                    ADMIN_ID, REQUEST_ID, Optional.empty(), Optional.empty(), ACTION_AT)))
        .isEqualTo(new RejectStudioRequestOutcome.NotFound());
    assertThat(
            repository.rejectRequest(
                new RejectStudioRequestCommand(
                    ADMIN_ID, REQUEST_ID, Optional.empty(), Optional.empty(), ACTION_AT)))
        .isEqualTo(new RejectStudioRequestOutcome.AlreadyTerminal());

    var bareRejected =
        (RejectStudioRequestOutcome.Rejected)
            repository.rejectRequest(
                new RejectStudioRequestCommand(
                    ADMIN_ID, REQUEST_ID, Optional.empty(), Optional.empty(), ACTION_AT));
    var dualReasonRejected =
        (RejectStudioRequestOutcome.Rejected)
            repository.rejectRequest(
                new RejectStudioRequestCommand(
                    ADMIN_ID,
                    REQUEST_ID,
                    Optional.of("Shared guidance"),
                    Optional.of("Private audit note"),
                    ACTION_AT));

    assertThat(bareRejected.request().status()).isEqualTo(StudioRequestStatus.REJECTED);
    assertThat(bareRejected.request().request().sharedReason()).isEmpty();
    assertThat(bareRejected.request().privateReason()).isEmpty();
    assertThat(dualReasonRejected.request().request().sharedReason()).contains("Shared guidance");
    assertThat(dualReasonRejected.request().privateReason()).contains("Private audit note");
    assertThat(dualReasonRejected.request().toString()).doesNotContain("Private audit note");
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private void enqueueRejectScenarios() {
    adminJdbcClient
        .enqueueEmptyQuery()
        .enqueueScalar(1)
        .enqueueEmptyQuery()
        .enqueueScalar(1)
        .enqueueQueryRow(lockedRequestRow(REQUESTER_ID))
        .enqueueUpdate(0)
        .enqueueScalar(1)
        .enqueueQueryRow(lockedRequestRow(REQUESTER_ID))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(rejectedAdminRow(ACTION_AT, null, null))
        .enqueueScalar(1)
        .enqueueQueryRow(lockedRequestRow(REQUESTER_ID))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(rejectedAdminRow(ACTION_AT, "Shared guidance", "Private audit note"));
  }

  private StudioRequestRepository createRepository() {
    var adminRunner = AdminTransactionRunner.create(new TransactionTemplate(adminTxManager));
    var userRlsRunner =
        UserRlsTransactionRunner.create(new TransactionTemplate(userTxManager), userJdbcClient);
    return StudioRequestRepository.create(
        adminJdbcClient, adminRunner, userJdbcClient, userRlsRunner);
  }

  private static ResultSet lockedRequestRow(UserId requestedByUserId) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "id",
            REQUEST_ID.value(),
            "requested_by_user_id",
            requestedByUserId.value(),
            "display_name",
            "Lantern Guild",
            "requested_alias",
            ALIAS.value(),
            "created_at",
            OffsetDateTime.ofInstant(CREATED_AT, ZoneOffset.UTC)));
  }

  private static ResultSet cancelledRequesterRow(Instant cancelledAt) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "id",
            REQUEST_ID.value(),
            "display_name",
            "Lantern Guild",
            "requested_alias",
            ALIAS.value(),
            "created_at",
            OffsetDateTime.ofInstant(CREATED_AT, ZoneOffset.UTC),
            "description",
            "Chamber larps",
            "request_note",
            "Seattle runs",
            "open_alias_present",
            false,
            "cancelled_at",
            OffsetDateTime.ofInstant(cancelledAt, ZoneOffset.UTC)));
  }

  private static ResultSet approvedAdminRow(Instant approvedAt) {
    var columns = new HashMap<String, Object>();
    columns.put("id", REQUEST_ID.value());
    columns.put("display_name", "Lantern Guild");
    columns.put("requested_alias", ALIAS.value());
    columns.put("created_at", OffsetDateTime.ofInstant(CREATED_AT, ZoneOffset.UTC));
    columns.put("open_alias_present", false);
    columns.put("approved_at", OffsetDateTime.ofInstant(approvedAt, ZoneOffset.UTC));
    columns.put("approved_studio_public_id", STUDIO_PUBLIC_ID.value());
    columns.put("approved_studio_alias", ALIAS.value());
    columns.put("requester_public_id", REQUESTER_PUBLIC_ID.value());
    columns.put("requester_display_name", "Ada Lovelace");
    columns.put("requester_email", "ada@example.org");
    columns.put("decided_by_public_id", ADMIN_PUBLIC_ID.value());
    columns.put("decided_by_email", "mod@example.org");
    return StubResultSets.fromMap(columns);
  }

  private static ResultSet rejectedAdminRow(
      Instant rejectedAt, @Nullable String sharedReason, @Nullable String privateReason) {
    var columns = new HashMap<String, Object>();
    columns.put("id", REQUEST_ID.value());
    columns.put("display_name", "Lantern Guild");
    columns.put("requested_alias", ALIAS.value());
    columns.put("created_at", OffsetDateTime.ofInstant(CREATED_AT, ZoneOffset.UTC));
    columns.put("open_alias_present", false);
    columns.put("rejected_at", OffsetDateTime.ofInstant(rejectedAt, ZoneOffset.UTC));
    columns.put("requester_public_id", REQUESTER_PUBLIC_ID.value());
    columns.put("requester_display_name", "Ada Lovelace");
    columns.put("requester_email", "ada@example.org");
    columns.put("decided_by_public_id", ADMIN_PUBLIC_ID.value());
    columns.put("decided_by_email", "mod@example.org");
    if (sharedReason != null) {
      columns.put("shared_reason", sharedReason);
    }
    if (privateReason != null) {
      columns.put("private_reason", privateReason);
    }
    return StubResultSets.fromMap(columns);
  }
}

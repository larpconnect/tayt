package org.larpconnect.tayt.database.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

final class StudioInviteRepositoryTest {
  private static final UserId ADMIN_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000080");
  private static final StudioInviteId INVITE_ID_1 =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000081");
  private static final StudioInviteId INVITE_ID_2 =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000082");
  private static final StudioInviteId INVITE_ID_3 =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000083");
  private static final StudioInviteId INVITE_ID_4 =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000084");
  private static final PublicStudioId STUDIO_PUBLIC_ID =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440081");
  private static final StudioAlias STUDIO_ALIAS = StudioAlias.parse("raven-collective");
  private static final Instant CREATED_AT = Instant.parse("2026-12-28T10:00:00Z");
  private static final Instant EXPIRES_AT = Instant.parse("2027-01-04T10:00:00Z");
  private static final Instant NOW = Instant.parse("2026-12-29T10:00:00Z");
  private static final String TOKEN_HASH =
      TokenDigests.sha256Base64Url("raw-invite-secret-for-repo-tests");

  private RecordingTransactionManager adminTxManager = new RecordingTransactionManager();
  private RecordingJdbcClient adminJdbcClient = new RecordingJdbcClient(adminTxManager);

  @BeforeEach
  void setUp() {
    adminTxManager = new RecordingTransactionManager();
    adminJdbcClient = new RecordingJdbcClient(adminTxManager);
  }

  @Test
  void createInvite_optionalAttributeCombinations_insertsAtomicallyAndBindsByteDigest() {
    adminJdbcClient
        .enqueueScalar(1)
        .enqueueUpdate(1)
        .enqueueScalar(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueScalar(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueScalar(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1);
    var repository = createRepository();

    var bare =
        (CreateStudioInviteOutcome.Created)
            repository.createInvite(createCommand(Optional.empty(), Optional.empty()));
    var emailOnly =
        (CreateStudioInviteOutcome.Created)
            repository.createInvite(
                createCommand(Optional.of("Lead@Example.ORG"), Optional.empty()));
    var labelOnly =
        (CreateStudioInviteOutcome.Created)
            repository.createInvite(
                createCommand(Optional.empty(), Optional.of("  Spring cohort ")));
    var both =
        (CreateStudioInviteOutcome.Created)
            repository.createInvite(
                createCommand(Optional.of("Director@Example.ORG"), Optional.of("VIP invite")));

    assertThat(bare.invite().state()).isEqualTo(StudioInviteState.ACTIVE);
    assertThat(bare.invite().restrictedEmail()).isEmpty();
    assertThat(bare.invite().label()).isEmpty();
    assertThat(emailOnly.invite().restrictedEmail()).contains("lead@example.org");
    assertThat(labelOnly.invite().label()).contains("Spring cohort");
    assertThat(both.invite().restrictedEmail()).contains("director@example.org");
    assertThat(both.invite().label()).contains("VIP invite");
    assertCreatedInviteStatements();
  }

  private void assertCreatedInviteStatements() {
    assertThat(adminTxManager.commitCount()).isEqualTo(4);
    assertThat(adminJdbcClient.executedStatements())
        .allSatisfy(stmt -> assertThat(stmt.transactionActive()).isTrue());
    var insertStmt = adminJdbcClient.executedStatements().get(1);
    assertThat((byte[]) insertStmt.namedParams().get("tokenSha256"))
        .isEqualTo(TokenDigests.decodeBase64Url(TOKEN_HASH));
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void createInvite_nonAdminAndDbFailure_forbidsOrRollsBack() {
    adminJdbcClient
        .enqueueEmptyQuery()
        .enqueueScalar(1)
        .enqueueFailure(new DuplicateKeyException("studio_invites_token_sha256_key"));
    var repository = createRepository();

    var forbidden = repository.createInvite(createCommand(Optional.empty(), Optional.empty()));
    assertThat(forbidden).isEqualTo(new CreateStudioInviteOutcome.Forbidden());
    assertThat(adminTxManager.commitCount()).isEqualTo(1);
    assertThat(adminJdbcClient.executedStatements()).hasSize(1);

    assertThatThrownBy(
            () -> repository.createInvite(createCommand(Optional.empty(), Optional.empty())))
        .isInstanceOf(DuplicateKeyException.class);
    assertThat(adminTxManager.rollbackCount()).isEqualTo(1);
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void listInvites_paginatedStatesAndZeroTokenHash_mapsAllLifecyclesNewestFirst() {
    enqueuePaginatedInviteRows();
    var repository = createRepository();

    var page1 =
        (StudioInvitePageResult.Page) repository.listInvites(ADMIN_ID, 2, Optional.empty(), NOW);
    var page2 =
        (StudioInvitePageResult.Page)
            repository.listInvites(ADMIN_ID, 2, page1.nextPageToken(), NOW);
    var emptyPage =
        (StudioInvitePageResult.Page) repository.listInvites(ADMIN_ID, 20, Optional.of(""), NOW);

    assertThat(page1.invites())
        .extracting(StudioInviteRecord::state)
        .containsExactly(StudioInviteState.ACTIVE, StudioInviteState.EXPIRED);
    assertThat(page1.nextPageToken())
        .contains(StudioInvitePageCursor.encode(CREATED_AT.minusSeconds(10), INVITE_ID_2));
    assertThat(page2.invites())
        .extracting(StudioInviteRecord::state)
        .containsExactly(StudioInviteState.REVOKED, StudioInviteState.REDEEMED);
    assertThat(page2.invites().getLast().redeemedStudioPublicId()).contains(STUDIO_PUBLIC_ID);
    assertThat(page2.invites().getLast().redeemedStudioAlias()).contains(STUDIO_ALIAS);
    assertThat(page2.nextPageToken()).isEmpty();
    assertThat(emptyPage.invites()).isEmpty();
    assertThat(emptyPage.nextPageToken()).isEmpty();
    assertListInviteStatements();
  }

  private void enqueuePaginatedInviteRows() {
    var activeRow =
        inviteRow(
            INVITE_ID_1, CREATED_AT, EXPIRES_AT, "a@example.org", "Active", null, null, null, null);
    var expiredExactRow =
        inviteRow(
            INVITE_ID_2, CREATED_AT.minusSeconds(10), NOW, null, null, null, null, null, null);
    var revokedExpiredRow =
        inviteRow(
            INVITE_ID_3,
            CREATED_AT.minusSeconds(20),
            NOW.minusSeconds(5),
            null,
            "Revoked",
            null,
            NOW.minusSeconds(1),
            null,
            null);
    var redeemedExpiredRow =
        inviteRow(
            INVITE_ID_4,
            CREATED_AT.minusSeconds(30),
            NOW.minusSeconds(5),
            "r@example.org",
            null,
            NOW.minusSeconds(2),
            null,
            STUDIO_PUBLIC_ID,
            STUDIO_ALIAS);
    adminJdbcClient
        .enqueueScalar(1)
        .enqueueQueryRows(ImmutableList.of(activeRow, expiredExactRow, revokedExpiredRow))
        .enqueueScalar(1)
        .enqueueQueryRows(ImmutableList.of(revokedExpiredRow, redeemedExpiredRow))
        .enqueueScalar(1)
        .enqueueQueryRows(ImmutableList.of());
  }

  private void assertListInviteStatements() {
    var statements = adminJdbcClient.executedStatements();
    assertThat(statements.get(1).sql())
        .contains("ORDER BY i.created_at DESC, i.id DESC")
        .contains("LIMIT :limit")
        .doesNotContain("token_sha256");
    assertThat(statements.get(1).namedParams()).containsEntry("limit", 3);
    assertThat(statements.get(3).sql())
        .contains("WHERE (i.created_at, i.id) < (:cursorCreatedAt, :cursorInviteId)")
        .doesNotContain("token_sha256");
    assertThat(statements.get(3).namedParams())
        .containsEntry(
            "cursorCreatedAt",
            OffsetDateTime.ofInstant(CREATED_AT.minusSeconds(10), ZoneOffset.UTC))
        .containsEntry("cursorInviteId", INVITE_ID_2.value());
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void listInvites_forbiddenInvalidCursorAndInvalidPageSize_failsClosed() {
    assertThatThrownBy(() -> createRepository().listInvites(ADMIN_ID, 0, Optional.empty(), NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> createRepository().listInvites(ADMIN_ID, 101, Optional.empty(), NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(adminTxManager.beginCount()).isZero();

    adminJdbcClient.enqueueEmptyQuery().enqueueScalar(1);
    var repository = createRepository();

    var forbidden = repository.listInvites(ADMIN_ID, 20, Optional.of("tampered-cursor"), NOW);
    var invalidCursor = repository.listInvites(ADMIN_ID, 20, Optional.of("tampered-cursor"), NOW);

    assertThat(forbidden).isEqualTo(new StudioInvitePageResult.Forbidden());
    assertThat(invalidCursor).isEqualTo(new StudioInvitePageResult.InvalidPageToken());
    assertThat(adminJdbcClient.executedStatements()).hasSize(2);
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void revokeInvite_activeExpiredIdempotent_locksAndRecordsIdempotently() {
    var originalRevokeTime = NOW.minusSeconds(120);
    adminJdbcClient
        .enqueueScalar(1)
        .enqueueQueryRow(lockedInviteRow(INVITE_ID_1, CREATED_AT))
        .enqueueEmptyQuery()
        .enqueueUpdate(1)
        .enqueueQueryRow(
            inviteRow(INVITE_ID_1, CREATED_AT, EXPIRES_AT, null, "Active", null, NOW, null, null))
        .enqueueScalar(1)
        .enqueueQueryRow(lockedInviteRow(INVITE_ID_2, CREATED_AT))
        .enqueueEmptyQuery()
        .enqueueUpdate(0)
        .enqueueQueryRow(
            inviteRow(
                INVITE_ID_2,
                CREATED_AT,
                NOW.minusSeconds(5),
                null,
                "Expired",
                null,
                originalRevokeTime,
                null,
                null));
    var repository = createRepository();

    var fresh =
        (RevokeStudioInviteOutcome.Revoked) repository.revokeInvite(ADMIN_ID, INVITE_ID_1, NOW);
    var idempotent =
        (RevokeStudioInviteOutcome.Revoked) repository.revokeInvite(ADMIN_ID, INVITE_ID_2, NOW);

    assertThat(fresh.invite().state()).isEqualTo(StudioInviteState.REVOKED);
    assertThat(fresh.invite().revokeTime()).contains(NOW);
    assertThat(idempotent.invite().state()).isEqualTo(StudioInviteState.REVOKED);
    assertThat(idempotent.invite().revokeTime()).contains(originalRevokeTime);
    assertThat(adminJdbcClient.executedStatements().get(1).sql())
        .contains("FOR NO KEY UPDATE")
        .doesNotContain("FOR UPDATE");
    assertThat(adminJdbcClient.executedStatements().get(3).sql())
        .contains("ON CONFLICT (invite_id) DO NOTHING");
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void revokeInvite_redeemedMissingForbiddenAndFailure_rejectsOrRollsBack() {
    adminJdbcClient
        .enqueueScalar(1)
        .enqueueQueryRow(lockedInviteRow(INVITE_ID_3, CREATED_AT))
        .enqueueScalar(1)
        .enqueueScalar(1)
        .enqueueEmptyQuery()
        .enqueueEmptyQuery()
        .enqueueScalar(1)
        .enqueueFailure(new DuplicateKeyException("unexpected failure"));
    var repository = createRepository();

    assertThat(repository.revokeInvite(ADMIN_ID, INVITE_ID_3, NOW))
        .isEqualTo(new RevokeStudioInviteOutcome.AlreadyRedeemed());
    assertThat(repository.revokeInvite(ADMIN_ID, INVITE_ID_4, NOW))
        .isEqualTo(new RevokeStudioInviteOutcome.NotFound());
    assertThat(repository.revokeInvite(ADMIN_ID, INVITE_ID_4, NOW))
        .isEqualTo(new RevokeStudioInviteOutcome.Forbidden());
    assertThatThrownBy(() -> repository.revokeInvite(ADMIN_ID, INVITE_ID_4, NOW))
        .isInstanceOf(DuplicateKeyException.class);
    assertThat(adminTxManager.rollbackCount()).isEqualTo(1);
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void revokeInvite_clockSkewBehindCreatedAt_clampsRevokedAtToCreatedAt() {
    var skewedRevokedAt = CREATED_AT.minusSeconds(1);
    adminJdbcClient
        .enqueueScalar(1)
        .enqueueQueryRow(lockedInviteRow(INVITE_ID_1, CREATED_AT))
        .enqueueEmptyQuery()
        .enqueueUpdate(1)
        .enqueueQueryRow(
            inviteRow(
                INVITE_ID_1, CREATED_AT, EXPIRES_AT, null, "Skewed", null, CREATED_AT, null, null));
    var repository = createRepository();

    var outcome =
        (RevokeStudioInviteOutcome.Revoked)
            repository.revokeInvite(ADMIN_ID, INVITE_ID_1, skewedRevokedAt);

    assertThat(outcome.invite().state()).isEqualTo(StudioInviteState.REVOKED);
    assertThat(outcome.invite().revokeTime()).contains(CREATED_AT);
    assertThat(adminJdbcClient.executedStatements().get(3).namedParams())
        .containsEntry("revokedAt", OffsetDateTime.ofInstant(CREATED_AT, ZoneOffset.UTC));
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private StudioInviteRepository createRepository() {
    var adminRunner = AdminTransactionRunner.create(new TransactionTemplate(adminTxManager));
    return StudioInviteRepository.create(adminJdbcClient, adminRunner);
  }

  private static ResultSet lockedInviteRow(StudioInviteId id, Instant createdAt) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "id", id.value(), "created_at", OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC)));
  }

  private static CreateStudioInviteCommand createCommand(
      Optional<String> restrictedEmail, Optional<String> label) {
    return new CreateStudioInviteCommand(
        INVITE_ID_1, TOKEN_HASH, ADMIN_ID, restrictedEmail, label, CREATED_AT, EXPIRES_AT);
  }

  private static ResultSet inviteRow(
      StudioInviteId id,
      Instant createdAt,
      Instant expiresAt,
      @Nullable String restrictedEmail,
      @Nullable String label,
      @Nullable Instant redeemedAt,
      @Nullable Instant revokedAt,
      @Nullable PublicStudioId redeemedStudioPublicId,
      @Nullable StudioAlias redeemedStudioAlias) {
    var columns = ImmutableMap.<String, Object>builder();
    columns.put("id", id.value());
    columns.put("created_at", OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC));
    columns.put("expires_at", OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC));
    if (restrictedEmail != null) {
      columns.put("restricted_email", restrictedEmail);
    }
    if (label != null) {
      columns.put("label", label);
    }
    if (redeemedAt != null) {
      columns.put("redeemed_at", OffsetDateTime.ofInstant(redeemedAt, ZoneOffset.UTC));
    }
    if (revokedAt != null) {
      columns.put("revoked_at", OffsetDateTime.ofInstant(revokedAt, ZoneOffset.UTC));
    }
    if (redeemedStudioPublicId != null) {
      columns.put("redeemed_studio_public_id", redeemedStudioPublicId.value());
    }
    if (redeemedStudioAlias != null) {
      columns.put("redeemed_studio_alias", redeemedStudioAlias.value());
    }
    return StubResultSets.fromMap(columns.buildOrThrow());
  }
}

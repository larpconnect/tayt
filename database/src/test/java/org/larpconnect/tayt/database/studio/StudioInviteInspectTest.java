package org.larpconnect.tayt.database.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableMap;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.springframework.transaction.support.TransactionTemplate;

final class StudioInviteInspectTest {
  private static final UserId CALLER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000090");
  private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
  private static final Instant FUTURE_EXPIRE = Instant.parse("2027-01-05T12:00:00Z");
  private static final String TOKEN_HASH =
      TokenDigests.sha256Base64Url("raw-invite-secret-for-inspect");

  private RecordingTransactionManager adminTxManager = new RecordingTransactionManager();
  private RecordingJdbcClient adminJdbcClient = new RecordingJdbcClient(adminTxManager);

  @BeforeEach
  void setUp() {
    adminTxManager = new RecordingTransactionManager();
    adminJdbcClient = new RecordingJdbcClient(adminTxManager);
  }

  @Test
  void inspectInvite_invalidDigest_failsBeforeOpeningTransaction() {
    var repository = createRepository();

    assertThatThrownBy(() -> repository.inspectInvite(CALLER_ID, "  ", NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            repository.inspectInvite(CALLER_ID, TokenDigests.encodeBase64Url(new byte[16]), NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> repository.inspectInvite(CALLER_ID, TOKEN_HASH + "=", NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> repository.inspectInvite(CALLER_ID, " " + TOKEN_HASH, NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> repository.inspectInvite(CALLER_ID, TOKEN_HASH + " ", NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> repository.inspectInvite(CALLER_ID, "\u2003" + TOKEN_HASH, NOW)) // EM SPACE
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            repository.inspectInvite(CALLER_ID, TOKEN_HASH + "\u3000", NOW)) // IDEOGRAPHIC SPACE
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(adminTxManager.beginCount()).isZero();
    assertThat(adminJdbcClient.executedStatements()).isEmpty();
  }

  @Test
  void inspectInvite_allSixOutcomes_evaluatesReadOnlyWithVerifiedEmailJoin() {
    adminJdbcClient
        .enqueueEmptyQuery()
        .enqueueQueryRow(inspectionRow(FUTURE_EXPIRE, true, false, false, false))
        .enqueueQueryRow(inspectionRow(FUTURE_EXPIRE, false, true, false, false))
        .enqueueQueryRow(inspectionRow(NOW, false, false, false, false))
        .enqueueQueryRow(inspectionRow(NOW.minusSeconds(1), false, false, false, false))
        .enqueueQueryRow(inspectionRow(FUTURE_EXPIRE, false, false, true, false))
        .enqueueQueryRow(inspectionRow(FUTURE_EXPIRE, false, false, false, false))
        .enqueueQueryRow(inspectionRow(FUTURE_EXPIRE, false, false, true, true));
    var repository = createRepository();

    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.InvalidToken());
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.AlreadyRedeemed());
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.Revoked());
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.Expired());
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.Expired());
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.EmailMismatch());
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.Usable(FUTURE_EXPIRE));
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.Usable(FUTURE_EXPIRE));

    assertThat(adminTxManager.commitCount()).isEqualTo(8);
    assertThat(adminJdbcClient.executedStatements())
        .allSatisfy(stmt -> {
          assertThat(stmt.transactionActive()).isTrue();
          assertThat(stmt.sql())
              .contains("FROM tayt_admin.studio_invites")
              .contains("tayt_user.user_emails")
              .contains("tayt_user.user_email_verifications")
              .doesNotContain("FOR UPDATE")
              .doesNotContain("FOR NO KEY UPDATE")
              .doesNotContain("INSERT");
          assertThat((byte[]) stmt.namedParams().get("tokenSha256"))
              .isEqualTo(TokenDigests.decodeBase64Url(TOKEN_HASH));
          assertThat(stmt.namedParams()).containsEntry("callerUserId", CALLER_ID.value());
        });
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void inspectInvite_overlappingConditions_enforcesStrictPrecedence() {
    adminJdbcClient
        .enqueueQueryRow(inspectionRow(NOW.minusSeconds(10), true, true, true, false))
        .enqueueQueryRow(inspectionRow(NOW.minusSeconds(10), true, false, false, false))
        .enqueueQueryRow(inspectionRow(FUTURE_EXPIRE, true, true, false, false))
        .enqueueQueryRow(inspectionRow(NOW.minusSeconds(10), false, true, true, false))
        .enqueueQueryRow(inspectionRow(NOW.minusSeconds(10), false, true, false, false))
        .enqueueQueryRow(inspectionRow(NOW, false, false, true, false))
        .enqueueQueryRow(inspectionRow(NOW.minusSeconds(1), false, false, true, false));
    var repository = createRepository();

    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.AlreadyRedeemed());
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.AlreadyRedeemed());
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.AlreadyRedeemed());
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.Revoked());
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.Revoked());
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.Expired());
    assertThat(repository.inspectInvite(CALLER_ID, TOKEN_HASH, NOW))
        .isEqualTo(new InspectStudioInviteOutcome.Expired());
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private StudioInviteRepository createRepository() {
    var adminRunner = AdminTransactionRunner.create(new TransactionTemplate(adminTxManager));
    return StudioInviteRepository.create(adminJdbcClient, adminRunner);
  }

  private static ResultSet inspectionRow(
      Instant expireTime,
      boolean redeemed,
      boolean revoked,
      boolean emailRestricted,
      boolean verifiedEmailMatches) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "expires_at",
            OffsetDateTime.ofInstant(expireTime, ZoneOffset.UTC),
            "redeemed",
            redeemed,
            "revoked",
            revoked,
            "email_restricted",
            emailRestricted,
            "verified_email_matches",
            verifiedEmailMatches));
  }
}

package org.larpconnect.tayt.database.studio;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableMap;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

final class StudioRepositoryInviteCreateTest {
  private static final UserId ACTOR_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000095");
  private static final StudioId STUDIO_ID = StudioId.parse("01960b6a-7e20-7c10-8000-000000000096");
  private static final PublicStudioId PUBLIC_ID =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440096");
  private static final StudioInviteId INVITE_ID =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000097");
  private static final StudioAlias ALIAS = StudioAlias.parse("emerald-troupe");
  private static final Instant NOW = Instant.parse("2026-12-29T14:00:00Z");
  private static final Instant FUTURE_EXPIRE = Instant.parse("2027-01-05T14:00:00Z");
  private static final OffsetDateTime NOW_UTC = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);
  private static final String TOKEN_HASH =
      TokenDigests.sha256Base64Url("raw-invite-secret-for-studio-create");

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
  void createStudio_withValidInviteInAdminApprovalMode_locksUsersThenInviteAndReservesAlias() {
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedInviteRow(INVITE_ID, FUTURE_EXPIRE))
        .enqueueQueryRow(redemptionStateRow(false, false, true, true))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1);
    var repository = createRepository();

    var outcome =
        repository.createStudio(
            inviteCommand(
                Optional.of("Invited studio description."), StudioCreationMode.ADMIN_APPROVAL, 1));

    assertThat(outcome)
        .isEqualTo(
            new CreateStudioOutcome.Created(
                new StudioRecord(
                    STUDIO_ID,
                    PUBLIC_ID,
                    ALIAS,
                    "Emerald Troupe",
                    Optional.of("Invited studio description."),
                    true,
                    NOW,
                    NOW),
                Optional.of(INVITE_ID)));
    assertThat(adminTxManager.beginCount()).isEqualTo(1);
    assertThat(adminTxManager.commitCount()).isEqualTo(1);
    assertThat(userTxManager.beginCount()).isZero();
    assertInviteCreationStatements();
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private void assertInviteCreationStatements() {
    var statements = adminJdbcClient.executedStatements();
    assertThat(statements).hasSize(9);
    assertThat(statements).allSatisfy(stmt -> assertThat(stmt.transactionActive()).isTrue());
    assertThat(statements.get(0).sql())
        .contains("FROM tayt_user.users")
        .contains("FOR NO KEY UPDATE")
        .doesNotContain("FOR UPDATE");
    assertThat(statements.get(2).sql())
        .contains("FROM tayt_admin.studio_invites")
        .contains("FOR NO KEY UPDATE")
        .doesNotContain("FOR UPDATE");
    assertThat((byte[]) statements.get(2).namedParams().get("tokenSha256"))
        .isEqualTo(TokenDigests.decodeBase64Url(TOKEN_HASH));
    assertThat(statements.get(3).sql())
        .contains("tayt_admin.studio_invite_redemptions")
        .contains("tayt_user.user_emails")
        .contains("tayt_user.user_email_verifications");
    assertThat(statements).noneMatch(stmt -> stmt.sql().contains("COUNT(*)"));
    assertThat(statements.get(4).sql()).contains("INSERT INTO tayt_admin.reserved_studio_aliases");
    assertThat(statements.get(4).namedParams()).containsEntry("alias", "emerald-troupe");
    assertThat(statements.get(5).sql()).contains("INSERT INTO tayt_user.studios");
    assertThat(statements.get(6).sql()).contains("INSERT INTO tayt_user.studio_descriptions");
    assertThat(statements.get(7).sql()).contains("INSERT INTO tayt_user.studio_admins");
    assertThat(statements.get(8).sql())
        .contains("INSERT INTO tayt_admin.studio_invite_redemptions");
    assertThat(statements.get(8).namedParams())
        .containsEntry("inviteId", INVITE_ID.value())
        .containsEntry("studioId", STUDIO_ID.value())
        .containsEntry("redeemedByUserId", ACTOR_ID.value())
        .containsEntry("redeemedAt", NOW_UTC);
  }

  @Test
  void createStudio_withUnrestrictedInviteInSelfServeWithoutDescription_commitsRedemption() {
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(true, true))
        .enqueueQueryRow(lockedInviteRow(INVITE_ID, FUTURE_EXPIRE))
        .enqueueQueryRow(redemptionStateRow(false, false, false, false))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1);
    var repository = createRepository();

    var outcome =
        repository.createStudio(inviteCommand(Optional.empty(), StudioCreationMode.SELF_SERVE, 1));

    assertThat(outcome)
        .isEqualTo(
            new CreateStudioOutcome.Created(
                new StudioRecord(
                    STUDIO_ID,
                    PUBLIC_ID,
                    ALIAS,
                    "Emerald Troupe",
                    Optional.empty(),
                    true,
                    NOW,
                    NOW),
                Optional.of(INVITE_ID)));
    assertThat(adminJdbcClient.executedStatements()).hasSize(8);
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void createStudio_preOnboardingAndMissingActorWithInvite_rejectsWithoutLockingInvite() {
    adminJdbcClient
        .enqueueEmptyQuery()
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, false))
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(true, false));
    var repository = createRepository();

    var missingActor =
        repository.createStudio(inviteCommand(Optional.empty(), StudioCreationMode.INVITE_ONLY, 1));
    var regularNotOnboarded =
        repository.createStudio(inviteCommand(Optional.empty(), StudioCreationMode.INVITE_ONLY, 1));
    var adminNotOnboarded =
        repository.createStudio(inviteCommand(Optional.empty(), StudioCreationMode.INVITE_ONLY, 1));

    assertThat(missingActor).isEqualTo(new CreateStudioOutcome.ActorNotFound());
    assertThat(regularNotOnboarded).isEqualTo(new CreateStudioOutcome.OnboardingRequired());
    assertThat(adminNotOnboarded).isEqualTo(new CreateStudioOutcome.OnboardingRequired());
    assertThat(adminJdbcClient.executedStatements())
        .hasSize(5)
        .noneMatch(stmt -> stmt.sql().contains("studio_invites"));
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void createStudio_invalidInviteStatesAndPrecedence_rejectsWithoutWrites() {
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueEmptyQuery()
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedInviteRow(INVITE_ID, NOW.minusSeconds(1)))
        .enqueueQueryRow(redemptionStateRow(true, true, true, false))
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedInviteRow(INVITE_ID, NOW.minusSeconds(1)))
        .enqueueQueryRow(redemptionStateRow(false, true, true, false))
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedInviteRow(INVITE_ID, NOW))
        .enqueueQueryRow(redemptionStateRow(false, false, true, false))
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedInviteRow(INVITE_ID, FUTURE_EXPIRE))
        .enqueueQueryRow(redemptionStateRow(false, false, true, false));
    var repository = createRepository();

    assertThat(
            repository.createStudio(
                inviteCommand(Optional.empty(), StudioCreationMode.INVITE_ONLY, 1)))
        .isEqualTo(new CreateStudioOutcome.InviteNotFound());
    assertThat(
            repository.createStudio(
                inviteCommand(Optional.empty(), StudioCreationMode.INVITE_ONLY, 1)))
        .isEqualTo(new CreateStudioOutcome.InviteAlreadyRedeemed());
    assertThat(
            repository.createStudio(
                inviteCommand(Optional.empty(), StudioCreationMode.INVITE_ONLY, 1)))
        .isEqualTo(new CreateStudioOutcome.InviteRevoked());
    assertThat(
            repository.createStudio(
                inviteCommand(Optional.empty(), StudioCreationMode.INVITE_ONLY, 1)))
        .isEqualTo(new CreateStudioOutcome.InviteExpired());
    assertThat(
            repository.createStudio(
                inviteCommand(Optional.empty(), StudioCreationMode.INVITE_ONLY, 1)))
        .isEqualTo(new CreateStudioOutcome.InviteEmailMismatch());

    assertThat(adminTxManager.commitCount()).isEqualTo(5);
    assertThat(adminJdbcClient.executedStatements())
        .noneMatch(stmt -> stmt.sql().contains("INSERT INTO"));
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void createStudio_reservedAliasConflictOrRedemptionFailure_rollsBackWithoutConsumingInvite() {
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedInviteRow(INVITE_ID, FUTURE_EXPIRE))
        .enqueueQueryRow(redemptionStateRow(false, false, false, false))
        .enqueueFailure(
            new DuplicateKeyException(
                "ERROR: duplicate key value violates unique constraint"
                    + " \"reserved_studio_aliases_pkey\""))
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedInviteRow(INVITE_ID, FUTURE_EXPIRE))
        .enqueueQueryRow(redemptionStateRow(false, false, false, false))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueFailure(
            new DataIntegrityViolationException(
                "redemption failed", new SQLException("studio_invite_redemptions_pkey", "23505")));
    var repository = createRepository();

    var aliasConflict =
        repository.createStudio(
            inviteCommand(Optional.empty(), StudioCreationMode.ADMIN_APPROVAL, 1));
    assertThat(aliasConflict).isEqualTo(new CreateStudioOutcome.AliasAlreadyExists());
    assertThat(adminTxManager.rollbackCount()).isEqualTo(1);
    assertThat(adminTxManager.commitCount()).isZero();
    assertThat(adminJdbcClient.executedStatements())
        .noneMatch(stmt -> stmt.sql().contains("INSERT INTO tayt_user.studios"))
        .noneMatch(stmt -> stmt.sql().contains("INSERT INTO tayt_admin.studio_invite_redemptions"));

    assertThatThrownBy(() ->
            repository.createStudio(
                inviteCommand(Optional.empty(), StudioCreationMode.ADMIN_APPROVAL, 1)))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(adminTxManager.rollbackCount()).isEqualTo(2);
    assertThat(adminTxManager.commitCount()).isZero();
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void createStudio_withInviteClockSkewBehindCreatedAt_clampsRedeemedAtToCreatedAt() {
    var futureCreatedAt = NOW.plusSeconds(1);
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedInviteRow(INVITE_ID, futureCreatedAt, FUTURE_EXPIRE))
        .enqueueQueryRow(redemptionStateRow(false, false, false, false))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1);
    var repository = createRepository();

    var outcome =
        repository.createStudio(inviteCommand(Optional.empty(), StudioCreationMode.ADMIN_ONLY, 1));

    assertThat(outcome).isInstanceOf(CreateStudioOutcome.Created.class);
    var clampedRedeemTime =
        (OffsetDateTime)
            requireNonNull(
                adminJdbcClient.executedStatements().get(7).namedParams().get("redeemedAt"),
                "redeemedAt parameter must be bound");
    assertThat(clampedRedeemTime)
        .isEqualTo(OffsetDateTime.ofInstant(futureCreatedAt, ZoneOffset.UTC));
    var inviteRecord =
        new StudioInviteRecord(
            INVITE_ID,
            StudioInviteState.REDEEMED,
            futureCreatedAt,
            FUTURE_EXPIRE,
            Optional.empty(),
            Optional.empty(),
            Optional.of(clampedRedeemTime.toInstant()),
            Optional.empty(),
            Optional.of(PUBLIC_ID),
            Optional.of(ALIAS));
    assertThat(inviteRecord.redeemTime()).contains(futureCreatedAt);
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private StudioRepository createRepository() {
    var adminRunner = AdminTransactionRunner.create(new TransactionTemplate(adminTxManager));
    var userRlsRunner =
        UserRlsTransactionRunner.create(new TransactionTemplate(userTxManager), userJdbcClient);
    return StudioRepository.create(adminJdbcClient, adminRunner, userJdbcClient, userRlsRunner);
  }

  private static CreateStudioCommand inviteCommand(
      Optional<String> description, StudioCreationMode mode, int maxOwnedStudiosPerUser) {
    return new CreateStudioCommand(
        ACTOR_ID,
        STUDIO_ID,
        PUBLIC_ID,
        "Emerald Troupe",
        ALIAS,
        description,
        Optional.empty(),
        Optional.of(TOKEN_HASH),
        mode,
        maxOwnedStudiosPerUser,
        NOW);
  }

  private static ResultSet lockedUserRow(UserId userId) {
    return StubResultSets.fromMap(ImmutableMap.of("id", userId.value()));
  }

  private static ResultSet eligibilityRow(boolean instanceAdmin, boolean onboardingCompleted) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "instance_admin", instanceAdmin, "onboarding_completed", onboardingCompleted));
  }

  private static ResultSet lockedInviteRow(StudioInviteId inviteId, Instant expireTime) {
    return lockedInviteRow(inviteId, NOW.minusSeconds(60), expireTime);
  }

  private static ResultSet lockedInviteRow(
      StudioInviteId inviteId, Instant createTime, Instant expireTime) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "id",
            inviteId.value(),
            "created_at",
            OffsetDateTime.ofInstant(createTime, ZoneOffset.UTC),
            "expires_at",
            OffsetDateTime.ofInstant(expireTime, ZoneOffset.UTC)));
  }

  private static ResultSet redemptionStateRow(
      boolean redeemed, boolean revoked, boolean emailRestricted, boolean verifiedEmailMatches) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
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

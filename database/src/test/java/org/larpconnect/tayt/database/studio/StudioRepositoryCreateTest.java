package org.larpconnect.tayt.database.studio;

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
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

final class StudioRepositoryCreateTest {
  private static final UserId ACTOR_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000060");
  private static final UserId DELEGATE_OWNER_ID =
      UserId.parse("01960b6a-7e20-7c10-8000-000000000061");
  private static final StudioId STUDIO_ID = StudioId.parse("01960b6a-7e20-7c10-8000-000000000062");
  private static final PublicStudioId PUBLIC_ID =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440062");
  private static final StudioAlias ALIAS = StudioAlias.parse("emerald-troupe");
  private static final Instant NOW = Instant.parse("2026-12-28T14:00:00Z");
  private static final OffsetDateTime NOW_UTC = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);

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
  void createStudio_missingActor_returnsActorNotFound() {
    adminJdbcClient.enqueueEmptyQuery();
    var repository = createRepository();

    var outcome = repository.createStudio(selfServeCommand(Optional.empty(), Optional.empty()));

    assertThat(outcome).isEqualTo(new CreateStudioOutcome.ActorNotFound());
    assertThat(adminTxManager.commitCount()).isEqualTo(1);
    assertThat(adminJdbcClient.executedStatements()).hasSize(1);
    assertThat(adminJdbcClient.executedStatements().getFirst().sql())
        .contains("SELECT id")
        .contains("FROM tayt_user.users")
        .contains("FOR NO KEY UPDATE")
        .doesNotContain("FOR UPDATE");
  }

  @Test
  void createStudio_regularUserPolicyRejections_enforceOrderAndAdminApprovalGateWithoutWrites() {
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, false))
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueScalar(3L);
    var repository = createRepository();

    var ownerEmailForbidden =
        repository.createStudio(selfServeCommand(Optional.empty(), Optional.of("other@x.org")));
    var onboardingRequired =
        repository.createStudio(selfServeCommand(Optional.empty(), Optional.empty()));
    var adminOnly = repository.createStudio(modeCommand(StudioCreationMode.ADMIN_ONLY));
    var inviteOnly = repository.createStudio(modeCommand(StudioCreationMode.INVITE_ONLY));
    var adminApproval = repository.createStudio(modeCommand(StudioCreationMode.ADMIN_APPROVAL));
    var quotaExceeded =
        repository.createStudio(selfServeCommand(Optional.empty(), Optional.empty()));

    assertThat(ownerEmailForbidden).isEqualTo(new CreateStudioOutcome.OwnerEmailForbidden());
    assertThat(onboardingRequired).isEqualTo(new CreateStudioOutcome.OnboardingRequired());
    assertThat(adminOnly).isEqualTo(new CreateStudioOutcome.RegistrationRestricted());
    assertThat(inviteOnly).isEqualTo(new CreateStudioOutcome.RegistrationRestricted());
    assertThat(adminApproval).isEqualTo(new CreateStudioOutcome.ApprovalRequired());
    assertThat(quotaExceeded).isEqualTo(new CreateStudioOutcome.QuotaExceeded(3, 3));
    assertThat(adminTxManager.commitCount()).isEqualTo(6);
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void createStudio_regularUserWithinQuotaWithDescription_reservesAliasAndInsertsAtomically() {
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueScalar(2L)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1);
    var repository = createRepository();

    var outcome =
        repository.createStudio(
            selfServeCommand(Optional.of("Pacific Northwest\r\nlarps."), Optional.empty()));

    assertThat(outcome)
        .isEqualTo(
            new CreateStudioOutcome.Created(
                new StudioRecord(
                    STUDIO_ID,
                    PUBLIC_ID,
                    ALIAS,
                    "Emerald Troupe",
                    Optional.of("Pacific Northwest\nlarps."),
                    true,
                    NOW,
                    NOW),
                Optional.empty()));
    assertThat(adminTxManager.commitCount()).isEqualTo(1);
    assertThat(userTxManager.beginCount()).isZero();
    assertRegularCreationStatements();
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private void assertRegularCreationStatements() {
    var statements = adminJdbcClient.executedStatements();
    assertThat(statements).hasSize(7);
    assertThat(statements).allSatisfy(stmt -> assertThat(stmt.transactionActive()).isTrue());
    assertThat(statements.get(2).sql()).contains("COUNT(*)").contains("tayt_user.studio_admins");
    assertThat(statements.get(3).sql()).contains("INSERT INTO tayt_admin.reserved_studio_aliases");
    assertThat(statements.get(3).namedParams()).containsEntry("alias", "emerald-troupe");
    assertThat(statements.get(4).sql()).contains("INSERT INTO tayt_user.studios");
    assertThat(statements.get(4).namedParams())
        .containsEntry("id", STUDIO_ID.value())
        .containsEntry("publicId", PUBLIC_ID.value())
        .containsEntry("alias", "emerald-troupe")
        .containsEntry("createdAt", NOW_UTC)
        .containsEntry("updatedAt", NOW_UTC);
    assertThat(statements.get(5).sql()).contains("INSERT INTO tayt_user.studio_descriptions");
    assertThat(statements.get(5).namedParams())
        .containsEntry("description", "Pacific Northwest\nlarps.");
    assertThat(statements.get(6).sql()).contains("INSERT INTO tayt_user.studio_admins");
    assertThat(statements.get(6).namedParams()).containsEntry("userId", ACTOR_ID.value());
  }

  @Test
  void createStudio_instanceAdminInAdminApprovalWithoutDescription_skipsQuotaAndDescription() {
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(true, false))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1);
    var repository = createRepository();

    var outcome = repository.createStudio(modeCommand(StudioCreationMode.ADMIN_APPROVAL));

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
                Optional.empty()));
    assertThat(adminJdbcClient.executedStatements()).hasSize(5);
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void createStudio_instanceAdminWithOwnerEmail_delegatesOwnershipOrReturnsNotFound() {
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(true, true))
        .enqueueQueryRow(verifiedEmailOwnerRow(DELEGATE_OWNER_ID))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(true, true))
        .enqueueEmptyQuery();
    var repository = createRepository();

    var delegated =
        repository.createStudio(
            selfServeCommand(Optional.empty(), Optional.of("Director@Example.ORG")));
    var missingOwner =
        repository.createStudio(
            selfServeCommand(Optional.empty(), Optional.of("nobody@example.org")));

    assertThat(delegated)
        .isEqualTo(
            new CreateStudioOutcome.Created(
                new StudioRecord(
                    STUDIO_ID,
                    PUBLIC_ID,
                    ALIAS,
                    "Emerald Troupe",
                    Optional.empty(),
                    false,
                    NOW,
                    NOW),
                Optional.empty()));
    assertThat(missingOwner).isEqualTo(new CreateStudioOutcome.OwnerEmailNotFound());
    var statements = adminJdbcClient.executedStatements();
    assertThat(statements.get(2).sql())
        .contains("FROM tayt_user.user_emails e")
        .contains("JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id");
    assertThat(statements.get(2).namedParams()).containsEntry("email", "director@example.org");
    assertThat(statements.get(5).namedParams()).containsEntry("userId", DELEGATE_OWNER_ID.value());
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void createStudio_duplicateAliasOnReservedOrStudios_rollsBackAndReturnsAliasAlreadyExists() {
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(true, true))
        .enqueueFailure(
            new DuplicateKeyException(
                "ERROR: duplicate key value violates unique constraint"
                    + " \"reserved_studio_aliases_pkey\""))
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(true, true))
        .enqueueUpdate(1)
        .enqueueFailure(
            new DuplicateKeyException(
                "ERROR: duplicate key value violates unique constraint \"studios_alias_key\""));
    var repository = createRepository();

    var reservedConflict =
        repository.createStudio(selfServeCommand(Optional.empty(), Optional.empty()));
    var studiosConflict =
        repository.createStudio(selfServeCommand(Optional.empty(), Optional.empty()));

    assertThat(reservedConflict).isEqualTo(new CreateStudioOutcome.AliasAlreadyExists());
    assertThat(studiosConflict).isEqualTo(new CreateStudioOutcome.AliasAlreadyExists());
    assertThat(adminTxManager.beginCount()).isEqualTo(2);
    assertThat(adminTxManager.commitCount()).isZero();
    assertThat(adminTxManager.rollbackCount()).isEqualTo(2);
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void createStudio_nonAliasIntegrityViolation_rollsBackAndRethrows() {
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(true, true))
        .enqueueFailure(
            new DataIntegrityViolationException(
                "check failed", new SQLException("reserved_studio_aliases_alias_check", "23514")))
        .enqueueQueryRow(lockedUserRow(ACTOR_ID))
        .enqueueQueryRow(eligibilityRow(true, true))
        .enqueueUpdate(1)
        .enqueueFailure(
            new DataIntegrityViolationException(
                "check failed", new SQLException("studios_display_name_check", "23514")));
    var repository = createRepository();

    assertThatThrownBy(
            () -> repository.createStudio(selfServeCommand(Optional.empty(), Optional.empty())))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(
            () -> repository.createStudio(selfServeCommand(Optional.empty(), Optional.empty())))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(adminTxManager.rollbackCount()).isEqualTo(2);
    assertThat(adminTxManager.commitCount()).isZero();
  }

  private StudioRepository createRepository() {
    var adminRunner = AdminTransactionRunner.create(new TransactionTemplate(adminTxManager));
    var userRlsRunner =
        UserRlsTransactionRunner.create(new TransactionTemplate(userTxManager), userJdbcClient);
    return StudioRepository.create(adminJdbcClient, adminRunner, userJdbcClient, userRlsRunner);
  }

  private static CreateStudioCommand selfServeCommand(
      Optional<String> description, Optional<String> ownerEmail) {
    return new CreateStudioCommand(
        ACTOR_ID,
        STUDIO_ID,
        PUBLIC_ID,
        "Emerald Troupe",
        ALIAS,
        description,
        ownerEmail,
        Optional.empty(),
        StudioCreationMode.SELF_SERVE,
        3,
        NOW);
  }

  private static CreateStudioCommand modeCommand(StudioCreationMode mode) {
    return new CreateStudioCommand(
        ACTOR_ID,
        STUDIO_ID,
        PUBLIC_ID,
        "Emerald Troupe",
        ALIAS,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        mode,
        1,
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

  private static ResultSet verifiedEmailOwnerRow(UserId userId) {
    return StubResultSets.fromMap(ImmutableMap.of("user_id", userId.value()));
  }
}

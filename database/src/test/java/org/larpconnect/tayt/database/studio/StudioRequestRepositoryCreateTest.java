package org.larpconnect.tayt.database.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableMap;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

final class StudioRequestRepositoryCreateTest {
  private static final UserId USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000120");
  private static final UserId ADMIN_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000121");
  private static final StudioRequestId REQ_ID =
      StudioRequestId.parse("01960b6a-7e20-7c10-8000-000000000122");
  private static final StudioAlias ALIAS = StudioAlias.parse("lantern-guild");
  private static final Instant CREATED_AT = Instant.parse("2026-12-30T10:00:00Z");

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
  void createRequest_policyAndQuotaRejections_enforcePrecedenceWithoutWrites() {
    adminJdbcClient
        .enqueueEmptyQuery()
        .enqueueQueryRow(lockedUserRow(USER_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(lockedUserRow(ADMIN_ID))
        .enqueueQueryRow(eligibilityRow(true, true))
        .enqueueQueryRow(lockedUserRow(USER_ID))
        .enqueueQueryRow(eligibilityRow(false, false))
        .enqueueQueryRow(lockedUserRow(USER_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(quotaCountsRow(1, 0))
        .enqueueQueryRow(lockedUserRow(USER_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(quotaCountsRow(0, 3));
    var repository = createRepository();

    assertThat(repository.createRequest(createCmd(StudioCreationMode.ADMIN_APPROVAL, 1, 3)))
        .isEqualTo(new CreateStudioRequestOutcome.ActorNotFound());
    assertThat(repository.createRequest(createCmd(StudioCreationMode.SELF_SERVE, 1, 3)))
        .isEqualTo(new CreateStudioRequestOutcome.RegistrationModeForbidden());
    assertThat(repository.createRequest(createCmd(StudioCreationMode.ADMIN_APPROVAL, 1, 3)))
        .isEqualTo(new CreateStudioRequestOutcome.InstanceAdminDirectCreateRequired());
    assertThat(repository.createRequest(createCmd(StudioCreationMode.ADMIN_APPROVAL, 1, 3)))
        .isEqualTo(new CreateStudioRequestOutcome.OnboardingRequired());
    assertThat(repository.createRequest(createCmd(StudioCreationMode.ADMIN_APPROVAL, 1, 3)))
        .isEqualTo(new CreateStudioRequestOutcome.OpenRequestLimitReached(1, 1));
    assertThat(repository.createRequest(createCmd(StudioCreationMode.ADMIN_APPROVAL, 2, 3)))
        .isEqualTo(new CreateStudioRequestOutcome.OwnershipQuotaReached(3, 0, 3));

    assertThat(adminJdbcClient.executedStatements())
        .noneMatch(stmt -> stmt.sql().contains("INSERT INTO"));
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void createRequest_withinQuotasWithAndWithoutOptionals_reservesAliasAndCommitsPendingRecord() {
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(USER_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(quotaCountsRow(0, 2))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(lockedUserRow(USER_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(quotaCountsRow(0, 0))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1);
    var repository = createRepository();

    var fullCreated =
        (CreateStudioRequestOutcome.Created)
            repository.createRequest(
                new CreateStudioRequestCommand(
                    USER_ID,
                    REQ_ID,
                    "Lantern Guild",
                    ALIAS,
                    Optional.of("Chamber larps"),
                    Optional.of("Monthly runs"),
                    StudioCreationMode.ADMIN_APPROVAL,
                    1,
                    3,
                    CREATED_AT));
    var bareCreated =
        (CreateStudioRequestOutcome.Created)
            repository.createRequest(createCmd(StudioCreationMode.ADMIN_APPROVAL, 1, 3));

    assertThat(fullCreated.request().status()).isEqualTo(StudioRequestStatus.PENDING);
    assertThat(fullCreated.request().description()).contains("Chamber larps");
    assertThat(fullCreated.request().requestNote()).contains("Monthly runs");
    assertThat(bareCreated.request().description()).isEmpty();
    assertThat(bareCreated.request().requestNote()).isEmpty();
    assertThat(adminTxManager.commitCount()).isEqualTo(2);
    assertThat(userTxManager.beginCount()).isZero();
    assertCreateStatements();
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private void assertCreateStatements() {
    var statements = adminJdbcClient.executedStatements();
    assertThat(statements.get(0).sql())
        .contains("FROM tayt_user.users")
        .contains("FOR NO KEY UPDATE");
    assertThat(statements.get(3).sql()).contains("INSERT INTO tayt_admin.reserved_studio_aliases");
    assertThat(statements.get(4).sql()).contains("INSERT INTO tayt_admin.studio_requests");
    assertThat(statements.get(5).sql())
        .contains("INSERT INTO tayt_admin.studio_request_open_aliases");
    assertThat(statements.get(6).sql())
        .contains("INSERT INTO tayt_admin.studio_request_descriptions");
    assertThat(statements.get(7).sql()).contains("INSERT INTO tayt_admin.studio_request_notes");
  }

  @Test
  void createRequest_aliasConflictsAndNonAliasFailure_rollsBackTransaction() {
    adminJdbcClient
        .enqueueQueryRow(lockedUserRow(USER_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(quotaCountsRow(0, 0))
        .enqueueFailure(new DuplicateKeyException("reserved_studio_aliases_pkey"))
        .enqueueQueryRow(lockedUserRow(USER_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(quotaCountsRow(0, 0))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueFailure(new DuplicateKeyException("studio_request_open_aliases_alias_key"))
        .enqueueQueryRow(lockedUserRow(USER_ID))
        .enqueueQueryRow(eligibilityRow(false, true))
        .enqueueQueryRow(quotaCountsRow(0, 0))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueFailure(
            new DataIntegrityViolationException(
                "fk failure", new SQLException("open_aliases_fk", "23503")));
    var repository = createRepository();

    assertThat(repository.createRequest(createCmd(StudioCreationMode.ADMIN_APPROVAL, 1, 3)))
        .isEqualTo(new CreateStudioRequestOutcome.AliasAlreadyExists());
    assertThat(repository.createRequest(createCmd(StudioCreationMode.ADMIN_APPROVAL, 1, 3)))
        .isEqualTo(new CreateStudioRequestOutcome.AliasAlreadyExists());
    assertThatThrownBy(
            () -> repository.createRequest(createCmd(StudioCreationMode.ADMIN_APPROVAL, 1, 3)))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(adminTxManager.rollbackCount()).isEqualTo(3);
    assertThat(adminTxManager.commitCount()).isZero();
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private StudioRequestRepository createRepository() {
    var adminRunner = AdminTransactionRunner.create(new TransactionTemplate(adminTxManager));
    var userRlsRunner =
        UserRlsTransactionRunner.create(new TransactionTemplate(userTxManager), userJdbcClient);
    return StudioRequestRepository.create(
        adminJdbcClient, adminRunner, userJdbcClient, userRlsRunner);
  }

  private static CreateStudioRequestCommand createCmd(
      StudioCreationMode mode, int maxOpen, int maxOwned) {
    return new CreateStudioRequestCommand(
        USER_ID,
        REQ_ID,
        "Lantern Guild",
        ALIAS,
        Optional.empty(),
        Optional.empty(),
        mode,
        maxOpen,
        maxOwned,
        CREATED_AT);
  }

  private static ResultSet lockedUserRow(UserId userId) {
    return StubResultSets.fromMap(ImmutableMap.of("id", userId.value()));
  }

  private static ResultSet eligibilityRow(boolean instanceAdmin, boolean onboardingCompleted) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "instance_admin", instanceAdmin, "onboarding_completed", onboardingCompleted));
  }

  private static ResultSet quotaCountsRow(int openRequestCount, int ownedStudioCount) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "open_request_count", openRequestCount, "owned_studio_count", ownedStudioCount));
  }
}
